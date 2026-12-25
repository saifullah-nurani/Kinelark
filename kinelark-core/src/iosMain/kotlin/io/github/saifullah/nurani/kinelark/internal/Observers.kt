@file:OptIn(ExperimentalForeignApi::class)

package io.github.saifullah.nurani.kinelark.internal

import io.github.saifullah.nurani.kinelark.kvo.KinelarkKeyValueObservingProtocol
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSKeyValueObservingOptionNew
import platform.Foundation.NSNotification
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSThread
import platform.Foundation.addObserver
import platform.Foundation.removeObserver
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.UIKit.UIApplicationWillEnterForegroundNotification
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

/** Runs [block] now when already on the main thread, otherwise as soon as the main thread is free. */
internal fun onMain(block: () -> Unit) {
    if (NSThread.isMainThread) block() else dispatch_async(dispatch_get_main_queue(), block)
}

/** Watches properties of an Objective-C object. [onChange] runs on the main thread. */
internal class PropertyObserver(
    private val target: NSObject,
    private val keys: List<String>,
    private val onChange: (key: String) -> Unit,
) : NSObject(), KinelarkKeyValueObservingProtocol {

    private var isActive = true

    init {
        keys.forEach { target.addObserver(this, forKeyPath = it, options = NSKeyValueObservingOptionNew, context = null) }
    }

    override fun observeValueForKeyPath(
        keyPath: String?,
        ofObject: Any?,
        change: Map<Any?, *>?,
        context: COpaquePointer?,
    ) {
        val key = keyPath ?: return
        onMain { if (isActive) onChange(key) }
    }

    fun stop() {
        if (!isActive) return
        isActive = false
        keys.forEach { target.removeObserver(this, forKeyPath = it) }
    }
}

/** Collects notification observers so they can all be removed together. */
internal class NotificationObservers {

    private val tokens = mutableListOf<Any>()

    /** [block] always runs on the main thread. */
    fun add(name: String?, sender: Any? = null, block: (NSNotification) -> Unit) {
        tokens += NSNotificationCenter.defaultCenter.addObserverForName(name, sender, NSOperationQueue.mainQueue) {
            it?.let(block)
        }
    }

    fun removeAll() {
        tokens.forEach(NSNotificationCenter.defaultCenter::removeObserver)
        tokens.clear()
    }
}

internal object ApplicationVisibility : AppVisibility {
    override fun observe(onChange: (visible: Boolean) -> Unit): () -> Unit {
        val observers = NotificationObservers()
        observers.add(UIApplicationDidEnterBackgroundNotification) { onChange(false) }
        observers.add(UIApplicationWillEnterForegroundNotification) { onChange(true) }
        return observers::removeAll
    }
}
