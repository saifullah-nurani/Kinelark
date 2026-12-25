package io.github.saifullah.nurani.kinelark.internal

import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner

/** The app is visible while at least one activity is started, which includes picture-in-picture. */
internal object ProcessVisibility : AppVisibility {
    override fun observe(onChange: (visible: Boolean) -> Unit): () -> Unit {
        val observer = object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) = onChange(true)
            override fun onStop(owner: LifecycleOwner) = onChange(false)
        }
        val lifecycle = ProcessLifecycleOwner.get().lifecycle
        lifecycle.addObserver(observer)
        return { lifecycle.removeObserver(observer) }
    }
}
