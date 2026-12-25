package io.github.saifullah.nurani.kinelark

/** How the video fills its view when the shapes differ. */
public enum class ResizeMode {
    /** Show the whole video, with bars if needed. */
    Fit,

    /** Fill the view and cut off what does not fit. */
    Crop,

    /** Fill the view and distort the video. */
    Stretch,
}

/** How Android draws the video. iOS ignores this. */
public enum class SurfaceType {
    /** `SurfaceView`. Uses the least power and is required for most protected video. */
    Surface,

    /** `TextureView`. Choose it when the video must fade, rotate or scale with other content. */
    Texture,
}
