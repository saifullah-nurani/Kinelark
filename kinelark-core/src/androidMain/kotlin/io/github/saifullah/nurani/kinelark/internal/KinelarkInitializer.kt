package io.github.saifullah.nurani.kinelark.internal

import android.content.Context
import androidx.startup.Initializer
import io.github.saifullah.nurani.kinelark.Kinelark

/** Hands the application context to the library when the app starts. */
internal class KinelarkInitializer : Initializer<Unit> {
    override fun create(context: Context) = Kinelark.initialize(context)
    override fun dependencies(): List<Class<out Initializer<*>>> = emptyList()
}
