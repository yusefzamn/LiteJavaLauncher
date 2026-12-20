#ifndef LITEJAVA_CRASH_HANDLER_H
#define LITEJAVA_CRASH_HANDLER_H

/* Sets the file the native backtrace is appended to (the game session log). */
void litejava_crash_set_path(const char *path);

/* Installs the handler for SIGSEGV, SIGBUS, SIGABRT, SIGFPE, SIGILL.
 * Safe to call more than once: it never installs itself on top of itself. */
void litejava_crash_install(void);


/* Writes /proc/self/maps to the session log at a non-signal checkpoint. */
void litejava_crash_dump_maps(const char *label);

#endif
