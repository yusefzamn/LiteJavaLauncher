#ifndef LITEJAVA_TOUCH_QUEUE_H
#define LITEJAVA_TOUCH_QUEUE_H

#include <pthread.h>

/* Shared between liblitejava (Android side, writes) and liblwjgl (JVM side, reads).
   The two libraries find each other through the LITEJAVA_TOUCH env variable,
   which holds this structure's address as hex. */

#define TOUCH_QUEUE_CAP 512

/* Current scaled game buffer dimensions, maintained by liblitejava's JNI bridge. */
int litejava_get_display_width(void);
int litejava_get_display_height(void);

/* Mirrors the fields of an X11 ButtonPress / ButtonRelease / MotionNotify event. */
typedef struct {
    int type;    /* 4 = ButtonPress, 5 = ButtonRelease, 6 = MotionNotify */
    int x;
    int y;
    int button;  /* 1 for the left (touch) button */
    int state;   /* X11 modifier mask, 0x100 = Button1Mask */
    long long atom; /* ClientMessage type (warp atom), used only for type 33 */
} touch_xevent_t;

typedef struct {
    pthread_mutex_t lock;
    unsigned head;
    unsigned count;
    touch_xevent_t ev[TOUCH_QUEUE_CAP];
    /* Virtual mouse cursor (game pixels). LWJGL grabs the mouse and warps it to the center,
       so a drag must move this cursor by the finger's delta, not jump to the finger position. */
    int vx;
    int vy;
    int tx;   /* last touch point */
    int ty;
    /* Monotonic time (ms) of the last LWJGL warp. Recent warps mean the mouse is grabbed (in game). */
    long long last_warp_ms;
    /* 1 while LWJGL has the pointer grabbed (in game), 0 when released (menus). Set by nGrabPointer/nUngrabPointer. */
    int grabbed;
} touch_queue_t;

#endif
