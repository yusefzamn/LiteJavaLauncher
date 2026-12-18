package com.litejava.launcher;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Reads and writes layouts. Two formats are understood:
 *  - the "mControlDataList" format (keys stored as GLFW codes, positions as expressions);
 *  - the same format with extra "litejava_*" fields, which is what this app writes.
 * Positions in the file are expressions such as "0.5 * (${screen_width} - ${width})", evaluated in dp.
 */
final class ControlsIo {
    static final class Result {
        List<Control> controls = new ArrayList<>();
        boolean actionsEnabled = true;
        int skipped;
    }

    // ---------- Writing ----------

    static String toJson(List<Control> controls, boolean actionsEnabled) {
        try {
            JSONArray list = new JSONArray();
            for (Control c : controls) {
                JSONObject o = new JSONObject();
                boolean joy = c.type == Control.TYPE_JOYSTICK;
                boolean mouseLeft = c.type == Control.TYPE_MOUSE_LEFT;
                boolean mouseRight = c.type == Control.TYPE_MOUSE_RIGHT;
                int glfw = (joy || mouseLeft || mouseRight) ? 0 : glfwFor(c.x11);
                JSONArray codes = new JSONArray().put(glfw).put(0).put(0).put(0);
                o.put("name", c.name)
                        .put("keycodes", codes)
                        .put("width", c.widthDp)
                        .put("height", c.heightDp)
                        .put("isToggle", c.toggle)
                        .put("isDynamicBtn", false)
                        .put("isHideable", true)
                        .put("isSwipeable", false)
                        .put("passThruEnabled", false)
                        .put("opacity", c.opacity)
                        .put("cornerRadius", (joy || c.circular) ? c.sizeDp / 2.0 : 0.0)
                        .put("bgColor", 1291845632)
                        .put("strokeColor", -1)
                        .put("strokeWidth", 0)
                        .put("dynamicX", fraction(c.xFrac) + " * (${screen_width} - ${width})")
                        .put("dynamicY", fraction(c.yFrac) + " * (${screen_height} - ${height})")
                        .put("litejava_id", c.id)
                        .put("litejava_type", joy ? "joystick" : mouseLeft ? "mouse_left" : mouseRight ? "mouse_right" : "key")
                        .put("litejava_shape", c.circular ? "circle" : "square")
                        .put("litejava_drag_aim", c.dragAim);
                list.put(o);
            }
            JSONObject root = new JSONObject();
            root.put("mControlDataList", list)
                    .put("mDrawerDataList", new JSONArray())
                    .put("scaledAt", 100.0)
                    .put("version", 3)
                    .put("litejava_actions_enabled", actionsEnabled);
            return root.toString(2);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String fraction(float f) {
        return String.format(java.util.Locale.US, "%.4f", Math.max(0f, Math.min(1f, f)));
    }

    // ---------- Reading ----------

    /** screenWdp/screenHdp: screen size in dp, used to turn expressions into fractions. */
    static Result fromJson(String text, float screenWdp, float screenHdp) throws Exception {
        JSONObject root = new JSONObject(text);
        Result r = new Result();
        r.actionsEnabled = root.optBoolean("litejava_actions_enabled", true);
        JSONArray list = root.optJSONArray("mControlDataList");
        if (list == null) throw new IllegalArgumentException("ملف الإعدادات لا يحتوي mControlDataList");
        for (int i = 0; i < list.length(); i++) {
            JSONObject o = list.getJSONObject(i);
            String name = o.optString("name", "");
            String liteType = o.optString("litejava_type", "");
            boolean joy = "joystick".equals(liteType);
            boolean mouseLeft = "mouse_left".equals(liteType);
            boolean mouseRight = "mouse_right".equals(liteType);
            float w = (float) o.optDouble("width", 56);
            float h = (float) o.optDouble("height", w);
            int widthDp = Math.max(10, Math.min(1000, Math.round(w)));
            int heightDp = Math.max(10, Math.min(1000, Math.round(h)));
            int sizeDp = joy ? widthDp : Math.max(widthDp, heightDp);

            Map<String, Double> vars = new HashMap<>();
            vars.put("screen_width", (double) screenWdp);
            vars.put("screen_height", (double) screenHdp);
            vars.put("width", (double) widthDp);
            vars.put("height", (double) heightDp);
            vars.put("margin", 0.0);
            vars.put("preferred_scale", 1.0);
            vars.put("right", (double) screenWdp);
            vars.put("bottom", (double) screenHdp);
            double x = Expr.eval(o.optString("dynamicX", "0"), vars);
            double y = Expr.eval(o.optString("dynamicY", "0"), vars);
            float xf = (float) (x / Math.max(1.0, screenWdp - widthDp));
            float yf = (float) (y / Math.max(1.0, screenHdp - heightDp));
            String id = o.optString("litejava_id", "c" + System.nanoTime() + i);

            if (joy || "Joystick".equals(name)) {
                r.controls.add(new Control(id, "عصا التحكم", Control.TYPE_JOYSTICK, 0, false,
                        clamp(xf), clamp(yf), sizeDp, clampOpacity((float) o.optDouble("opacity", 1.0))));
                continue;
            }
            if (mouseLeft || mouseRight) {
                Control mouse = new Control(id, mouseLeft ? "تكسير" : "بناء",
                        mouseLeft ? Control.TYPE_MOUSE_LEFT : Control.TYPE_MOUSE_RIGHT, 0,
                        o.optBoolean("isToggle", false), clamp(xf), clamp(yf), sizeDp,
                        (float) o.optDouble("opacity", 1.0));
                mouse.dragAim = o.optBoolean("litejava_drag_aim", false);
                mouse.widthDp = widthDp;
                mouse.heightDp = heightDp;
                mouse.circular = "circle".equals(o.optString("litejava_shape", sizeDp >= 60 ? "circle" : "square"));
                r.controls.add(mouse);
                continue;
            }
            int glfw = o.optJSONArray("keycodes") == null ? 0 : o.getJSONArray("keycodes").optInt(0, 0);
            int idx = KeyTable.indexOfGlfw(glfw);
            if (idx < 0 || name.isEmpty()) {         // mouse, popups, unknown keys are not supported yet
                r.skipped++;
                continue;
            }
            int x11 = KeyTable.X11[idx];
            Control keyControl = new Control(id, name, Control.TYPE_KEY, x11, o.optBoolean("isToggle", false),
                    clamp(xf), clamp(yf), sizeDp, clampOpacity((float) o.optDouble("opacity", 1.0)));
            keyControl.dragAim = o.optBoolean("litejava_drag_aim", false);
            keyControl.widthDp = widthDp;
            keyControl.heightDp = heightDp;
            keyControl.circular = "circle".equals(o.optString("litejava_shape", sizeDp >= 60 ? "circle" : "square"));
            r.controls.add(keyControl);
        }
        return r;
    }

    private static float clamp(float f) {
        return Math.max(0f, Math.min(1f, f));
    }

    private static float clampOpacity(float f) {
        return Math.max(0.10f, Math.min(1.0f, f));
    }

    static int glfwFor(int x11) {
        int i = -1;
        for (int k = 0; k < KeyTable.X11.length; k++) if (KeyTable.X11[k] == x11) { i = k; break; }
        return i < 0 ? 0 : KeyTable.GLFW[i];
    }

    // ---------- Tiny expression evaluator: + - * /, parentheses, ${var}, px(x) ----------

    static final class Expr {
        private final String s;
        private final Map<String, Double> vars;
        private int p;

        private Expr(String s, Map<String, Double> vars) {
            this.s = s;
            this.vars = vars;
        }

        static double eval(String text, Map<String, Double> vars) {
            Expr e = new Expr(text.replace(" ", ""), vars);
            double v = e.sum();
            return v;
        }

        private double sum() {
            double v = term();
            while (p < s.length() && (s.charAt(p) == '+' || s.charAt(p) == '-')) {
                char op = s.charAt(p++);
                double r = term();
                v = op == '+' ? v + r : v - r;
            }
            return v;
        }

        private double term() {
            double v = factor();
            while (p < s.length() && (s.charAt(p) == '*' || s.charAt(p) == '/')) {
                char op = s.charAt(p++);
                double r = factor();
                v = op == '*' ? v * r : (r == 0 ? 0 : v / r);
            }
            return v;
        }

        private double factor() {
            if (p < s.length() && s.charAt(p) == '-') { p++; return -factor(); }
            if (p < s.length() && s.charAt(p) == '(') {
                p++;
                double v = sum();
                if (p < s.length() && s.charAt(p) == ')') p++;
                return v;
            }
            if (s.startsWith("${", p)) {
                int end = s.indexOf('}', p);
                String name = s.substring(p + 2, end);
                p = end + 1;
                Double v = vars.get(name);
                return v == null ? 0 : v;
            }
            if (s.startsWith("px(", p)) {
                p += 3;
                double v = sum();
                if (p < s.length() && s.charAt(p) == ')') p++;
                return v;
            }
            int start = p;
            while (p < s.length() && (Character.isDigit(s.charAt(p)) || s.charAt(p) == '.')) p++;
            if (start == p) { p++; return 0; }   // unknown character: skip it
            return Double.parseDouble(s.substring(start, p));
        }
    }
}
