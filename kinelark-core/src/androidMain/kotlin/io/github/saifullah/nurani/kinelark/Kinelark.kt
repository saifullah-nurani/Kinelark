package io.github.saifullah.nurani.kinelark

import android.annotation.SuppressLint
import android.content.Context

/** Android setup. */
@SuppressLint("StaticFieldLeak") // Only ever holds the application context.
public object Kinelark {

    private var context: Context? = null

    /** Only needed when the app turns off AndroidX Startup. Call it from `Application.onCreate`. */
    @JvmStatic
    public fun initialize(context: Context) {
        this.context = context.applicationContext ?: context
    }

    internal val applicationContext: Context
        get() = checkNotNull(context) {
            "Kinelark has no Context. Call Kinelark.initialize(context) in Application.onCreate, " +
                "or keep androidx.startup.InitializationProvider in the manifest."
        }
}
