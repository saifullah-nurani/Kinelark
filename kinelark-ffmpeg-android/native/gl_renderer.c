// Draws YUV frames of any bit depth with OpenGL. The graphics chip converts the colors, and 10-bit video is dithered
// down to the 8 bits of the screen. HDR video gets the brightness of a normal screen.

#include "gl_renderer.h"

#include <EGL/egl.h>
#include <GLES3/gl3.h>
#include <android/log.h>
#include <libavutil/pixdesc.h>
#include <stdatomic.h>
#include <stdlib.h>
#include <string.h>

#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "KinelarkFfmpeg", __VA_ARGS__)

/** While another player holds the window, the same error comes back with every frame. */
static void log_egl_error(const char *what) {
    static atomic_int last;
    const EGLint error = eglGetError();
    if (atomic_exchange(&last, error) != error) LOGE("%s, EGL error 0x%x", what, error);
}

struct GlRenderer {
    ANativeWindow *window;
    EGLDisplay display;
    EGLContext context;
    EGLSurface surface;
    GLuint program;
    GLuint textures[3];
    struct { int width, height, bytes; } planes[3];
    int width, height; // Of the window
    GLint quarters, matrix, offset, scale, transfer, levels;
};

static const char *VERTEX_SHADER =
    "#version 300 es\n"
    "uniform int quarters;\n"
    "out vec2 at;\n"
    "void main() {\n"
    "  vec2 corner = vec2(float((gl_VertexID << 1) & 2), float(gl_VertexID & 2));\n"
    "  at = vec2(corner.x, 1.0 - corner.y);\n"
    "  if (quarters == 1) at = vec2(at.y, 1.0 - at.x);\n"
    "  if (quarters == 2) at = 1.0 - at;\n"
    "  if (quarters == 3) at = vec2(1.0 - at.y, at.x);\n"
    "  gl_Position = vec4(corner * 2.0 - 1.0, 0.0, 1.0);\n"
    "}\n";

static const char *FRAGMENT_SHADER =
    "#version 300 es\n"
    "precision highp float;\n"
    "uniform highp sampler2D planes[3];\n"
    "uniform mat3 matrix;\n"
    "uniform vec3 offset;\n"
    "uniform vec2 scale;\n"    // Turns the low and the high byte of a sample into 0..1
    "uniform int transfer;\n"  // 0: SDR, 1: PQ, 2: HLG
    "uniform float levels;\n"  // Steps of the video between black and white
    "in vec2 at;\n"
    "out vec4 color;\n"
    "vec3 toLight(vec3 c) {\n"  // 1.0 is the white of a normal screen, 203 cd/m2
    "  if (transfer == 1) {\n"
    "    vec3 p = pow(c, vec3(1.0 / 78.84375));\n"
    "    return pow(max(p - 0.8359375, 0.0) / (18.8515625 - 18.6875 * p), vec3(1.0 / 0.1593017578125)) * 10000.0 / 203.0;\n"
    "  }\n"
    "  vec3 scene = mix(c * c / 3.0, (exp((c - 0.55991073) / 0.17883277) + 0.28466892) / 12.0, step(0.5, c));\n"
    "  float y = dot(scene, vec3(0.2627, 0.6780, 0.0593));\n"
    "  return scene * pow(max(y, 1e-6), 0.2) * 1000.0 / 203.0;\n"
    "}\n"
    "vec3 toScreen(vec3 light) {\n"
    "  light = mat3(1.6605, -0.1246, -0.0182, -0.5876, 1.1329, -0.1006, -0.0728, -0.0083, 1.1187) * light;\n"
    "  light = max(light, 0.0);\n"
    "  float peak = max(max(light.r, light.g), max(light.b, 1e-6));\n"
    "  const float white = 1000.0 / 203.0;\n"
    "  float mapped = peak * (1.0 + peak / (white * white)) / (1.0 + peak);\n"
    "  return pow(min(light * mapped / peak * 1.25, 1.0), vec3(1.0 / 2.2));\n"
    "}\n"
    "void main() {\n"
    "  vec3 yuv = vec3(dot(texture(planes[0], at).rg, scale), dot(texture(planes[1], at).rg, scale), dot(texture(planes[2], at).rg, scale));\n"
    "  vec3 rgb = clamp(matrix * (yuv - offset), 0.0, 1.0);\n"
    "  if (transfer != 0) rgb = toScreen(toLight(rgb));\n"
    "  if (levels > 255.0) {\n"
    "    ivec2 p = ivec2(gl_FragCoord.xy) & 3;\n"
    "    int m = p.x ^ p.y;\n"
    "    float bayer = float(((m & 1) << 3) | ((p.y & 1) << 2) | (m & 2) | ((p.y & 2) >> 1)) / 16.0;\n"
    "    rgb += (bayer - 0.46875) / 255.0;\n"
    "  }\n"
    "  color = vec4(rgb, 1.0);\n"
    "}\n";

static GLuint compile(GLenum type, const char *text) {
    GLuint shader = glCreateShader(type);
    glShaderSource(shader, 1, &text, NULL);
    glCompileShader(shader);
    GLint ok = 0;
    glGetShaderiv(shader, GL_COMPILE_STATUS, &ok);
    if (ok) return shader;
    char log[512] = "";
    glGetShaderInfoLog(shader, sizeof log, NULL, log);
    LOGE("shader: %s", log);
    glDeleteShader(shader);
    return 0;
}

static bool create_program(GlRenderer *r) {
    GLuint vertex = compile(GL_VERTEX_SHADER, VERTEX_SHADER);
    GLuint fragment = compile(GL_FRAGMENT_SHADER, FRAGMENT_SHADER);
    if (!vertex || !fragment) return false;
    r->program = glCreateProgram();
    glAttachShader(r->program, vertex);
    glAttachShader(r->program, fragment);
    glLinkProgram(r->program);
    glDeleteShader(vertex);
    glDeleteShader(fragment);
    GLint ok = 0;
    glGetProgramiv(r->program, GL_LINK_STATUS, &ok);
    if (!ok) return false;
    glUseProgram(r->program);
    const GLint units[3] = {0, 1, 2};
    glUniform1iv(glGetUniformLocation(r->program, "planes"), 3, units);
    r->quarters = glGetUniformLocation(r->program, "quarters");
    r->matrix = glGetUniformLocation(r->program, "matrix");
    r->offset = glGetUniformLocation(r->program, "offset");
    r->scale = glGetUniformLocation(r->program, "scale");
    r->transfer = glGetUniformLocation(r->program, "transfer");
    r->levels = glGetUniformLocation(r->program, "levels");
    glGenTextures(3, r->textures);
    for (int i = 0; i < 3; i++) {
        glActiveTexture(GL_TEXTURE0 + i);
        glBindTexture(GL_TEXTURE_2D, r->textures[i]);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
    }
    return true;
}

GlRenderer *gl_renderer_create(ANativeWindow *window) {
    GlRenderer *r = calloc(1, sizeof *r);
    if (!r) return NULL;
    ANativeWindow_acquire(window);
    r->window = window;
    r->display = eglGetDisplay(EGL_DEFAULT_DISPLAY);
    r->context = EGL_NO_CONTEXT;
    r->surface = EGL_NO_SURFACE;
    const EGLint config_attributes[] = {
        EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT, EGL_SURFACE_TYPE, EGL_WINDOW_BIT,
        EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 8, EGL_NONE,
    };
    const EGLint context_attributes[] = {EGL_CONTEXT_CLIENT_VERSION, 3, EGL_NONE};
    EGLConfig config;
    EGLint count = 0;
    if (!eglInitialize(r->display, NULL, NULL) ||
        !eglChooseConfig(r->display, config_attributes, &config, 1, &count) || count < 1 ||
        (r->context = eglCreateContext(r->display, config, EGL_NO_CONTEXT, context_attributes)) == EGL_NO_CONTEXT ||
        (r->surface = eglCreateWindowSurface(r->display, config, window, NULL)) == EGL_NO_SURFACE ||
        !eglMakeCurrent(r->display, r->surface, r->surface, r->context) || !create_program(r)) {
        log_egl_error("no OpenGL output");
        gl_renderer_destroy(r);
        return NULL;
    }
    // ExoPlayer already decides when a frame is due.
    eglSwapInterval(r->display, 0);
    return r;
}

bool gl_renderer_supports(int pixel_format) {
    const AVPixFmtDescriptor *d = av_pix_fmt_desc_get(pixel_format);
    if (!d || d->flags & (AV_PIX_FMT_FLAG_BE | AV_PIX_FMT_FLAG_RGB | AV_PIX_FMT_FLAG_HWACCEL | AV_PIX_FMT_FLAG_PAL | AV_PIX_FMT_FLAG_FLOAT)) return false;
    if (d->nb_components == 1) return d->comp[0].step == (d->comp[0].depth + 7) / 8;
    if (d->nb_components < 3 || !(d->flags & AV_PIX_FMT_FLAG_PLANAR)) return false;
    for (int i = 0; i < 3; i++) if (d->comp[i].plane != i || d->comp[i].shift) return false;
    return true;
}

static void set_colors(GlRenderer *r, const AVFrame *frame, int depth, bool is_gray) {
    float kr = 0.2126f, kb = 0.0722f;
    int space = frame->colorspace;
    // The width counts, too: a film of 720p without its black bars has only 536 rows.
    if (space == AVCOL_SPC_UNSPECIFIED) space = frame->width >= 1280 || frame->height > 576 ? AVCOL_SPC_BT709 : AVCOL_SPC_SMPTE170M;
    if (space == AVCOL_SPC_BT470BG || space == AVCOL_SPC_SMPTE170M || space == AVCOL_SPC_FCC) kr = 0.299f, kb = 0.114f;
    if (space == AVCOL_SPC_BT2020_NCL || space == AVCOL_SPC_BT2020_CL) kr = 0.2627f, kb = 0.0593f;
    const float kg = 1 - kr - kb;

    const bool is_full = frame->color_range == AVCOL_RANGE_JPEG;
    const float max = (float) ((1 << depth) - 1), unit = (float) (1 << (depth - 8));
    const float y = is_full ? 1 : max / (219 * unit), c = is_gray ? 0 : is_full ? 1 : max / (224 * unit);
    const float matrix[9] = {
        y, y, y,
        0, -c * 2 * kb * (1 - kb) / kg, c * 2 * (1 - kb),
        c * 2 * (1 - kr), -c * 2 * kr * (1 - kr) / kg, 0,
    };
    glUniformMatrix3fv(r->matrix, 1, GL_FALSE, matrix);
    glUniform3f(r->offset, is_full ? 0 : 16 * unit / max, 128 * unit / max, 128 * unit / max);
    glUniform2f(r->scale, 255 / max, depth > 8 ? 255 * 256 / max : 0);
    glUniform1i(r->transfer, frame->color_trc == AVCOL_TRC_SMPTE2084 ? 1 : frame->color_trc == AVCOL_TRC_ARIB_STD_B67 ? 2 : 0);
    glUniform1f(r->levels, max);
}

bool gl_renderer_draw(GlRenderer *r, const AVFrame *frame, int quarters) {
    if (eglGetCurrentContext() != r->context && !eglMakeCurrent(r->display, r->surface, r->surface, r->context)) return false;
    const bool is_sideways = quarters & 1;
    const int window_width = is_sideways ? frame->height : frame->width, window_height = is_sideways ? frame->width : frame->height;
    if (r->width != window_width || r->height != window_height) {
        r->width = window_width;
        r->height = window_height;
        EGLint id = 0, count = 0;
        eglQueryContext(r->display, r->context, EGL_CONFIG_ID, &id);
        const EGLint attributes[] = {EGL_CONFIG_ID, id, EGL_NONE};
        EGLConfig config;
        eglChooseConfig(r->display, attributes, &config, 1, &count);
        // The new size counts from the next buffer on, so give the current one back. That also makes the window forget to
        // stretch the picture, so the size has to come after it. Otherwise a view of another size stays black.
        eglMakeCurrent(r->display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
        eglDestroySurface(r->display, r->surface);
        ANativeWindow_setBuffersGeometry(r->window, r->width, r->height, WINDOW_FORMAT_RGBA_8888);
        r->surface = count ? eglCreateWindowSurface(r->display, config, r->window, NULL) : EGL_NO_SURFACE;
        if (r->surface == EGL_NO_SURFACE || !eglMakeCurrent(r->display, r->surface, r->surface, r->context)) {
            log_egl_error("lost the window");
            return false;
        }
        eglSwapInterval(r->display, 0);
    }

    const AVPixFmtDescriptor *d = av_pix_fmt_desc_get(frame->format);
    const int depth = d->comp[0].depth, bytes = depth > 8 ? 2 : 1;
    const bool is_gray = d->nb_components == 1;
    glPixelStorei(GL_UNPACK_ALIGNMENT, 1);
    for (int i = 0; i < 3; i++) {
        const int plane = is_gray ? 0 : i;
        const int width = i && !is_gray ? AV_CEIL_RSHIFT(frame->width, d->log2_chroma_w) : frame->width;
        const int height = i && !is_gray ? AV_CEIL_RSHIFT(frame->height, d->log2_chroma_h) : frame->height;
        const GLenum format = bytes == 2 ? GL_RG : GL_RED;
        glActiveTexture(GL_TEXTURE0 + i);
        glBindTexture(GL_TEXTURE_2D, r->textures[i]);
        glPixelStorei(GL_UNPACK_ROW_LENGTH, frame->linesize[plane] / bytes);
        if (r->planes[i].width != width || r->planes[i].height != height || r->planes[i].bytes != bytes) {
            r->planes[i].width = width, r->planes[i].height = height, r->planes[i].bytes = bytes;
            glTexImage2D(GL_TEXTURE_2D, 0, bytes == 2 ? GL_RG8 : GL_R8, width, height, 0, format, GL_UNSIGNED_BYTE, frame->data[plane]);
        } else {
            glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, width, height, format, GL_UNSIGNED_BYTE, frame->data[plane]);
        }
    }
    set_colors(r, frame, depth, is_gray);
    glUniform1i(r->quarters, quarters);
    glViewport(0, 0, r->width, r->height);
    glDrawArrays(GL_TRIANGLES, 0, 3);
    return eglSwapBuffers(r->display, r->surface);
}

void gl_renderer_destroy(GlRenderer *r) {
    if (!r) return;
    if (r->context != EGL_NO_CONTEXT) {
        eglMakeCurrent(r->display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
        eglDestroyContext(r->display, r->context); // Also frees the textures and the program
    }
    if (r->surface != EGL_NO_SURFACE) eglDestroySurface(r->display, r->surface);
    // A decoder of the phone may use the window next. It chooses its own size.
    ANativeWindow_setBuffersGeometry(r->window, 0, 0, 0);
    ANativeWindow_release(r->window);
    free(r);
}
