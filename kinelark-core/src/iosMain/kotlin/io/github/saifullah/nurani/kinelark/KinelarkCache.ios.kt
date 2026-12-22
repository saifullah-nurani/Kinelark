package io.github.saifullah.nurani.kinelark

public actual object KinelarkCache {
    public actual suspend fun sizeBytes(): Long = 0L
    public actual suspend fun clear() {}
}
