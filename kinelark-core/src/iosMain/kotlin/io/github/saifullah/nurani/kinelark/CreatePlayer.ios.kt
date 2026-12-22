package io.github.saifullah.nurani.kinelark

import io.github.saifullah.nurani.kinelark.internal.ApplicationVisibility
import io.github.saifullah.nurani.kinelark.internal.AvEngine
import io.github.saifullah.nurani.kinelark.internal.DefaultKinelarkPlayer

internal actual fun createPlayer(config: PlayerConfig): KinelarkPlayer =
    DefaultKinelarkPlayer(config, AvEngine(config), ApplicationVisibility)

internal val KinelarkPlayer.avEngine: AvEngine?
    get() = (this as? DefaultKinelarkPlayer)?.engine as? AvEngine
