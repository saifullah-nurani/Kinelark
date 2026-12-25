package io.github.saifullah.nurani.kinelark

import io.github.saifullah.nurani.kinelark.internal.DefaultKinelarkPlayer
import io.github.saifullah.nurani.kinelark.internal.ExoEngine
import io.github.saifullah.nurani.kinelark.internal.ProcessVisibility

internal actual fun createPlayer(config: PlayerConfig): KinelarkPlayer =
    DefaultKinelarkPlayer(config, ExoEngine(Kinelark.applicationContext, config), ProcessVisibility)

internal val KinelarkPlayer.exoEngine: ExoEngine?
    get() = (this as? DefaultKinelarkPlayer)?.engine as? ExoEngine
