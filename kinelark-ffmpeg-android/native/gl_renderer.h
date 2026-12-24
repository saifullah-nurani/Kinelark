#pragma once

#include <android/native_window.h>
#include <libavutil/frame.h>
#include <stdbool.h>

typedef struct GlRenderer GlRenderer;

/** Draws frames into a window. All calls must come from one thread. Returns NULL when the window is gone or busy. */
GlRenderer *gl_renderer_create(ANativeWindow *window);

/** Whether the renderer can draw frames with this AVPixelFormat. */
bool gl_renderer_supports(int pixel_format);

/** Turns the frame clockwise by [quarters] of a circle. Returns false when the window takes no pictures any more. */
bool gl_renderer_draw(GlRenderer *renderer, const AVFrame *frame, int quarters);

/** Lets go of the window, so that another decoder can use it. */
void gl_renderer_destroy(GlRenderer *renderer);
