package com.ciallo.hyperbackground.hook.materials.liquid

/** Conservative ordering proof for the explicitly opted-in, same-Decor modal host. */
internal object OverlayBackdropOrder {
    fun sameWindow(rootA: Any?, rootB: Any?, tokenA: Any?, tokenB: Any?): Boolean =
        rootA != null && rootA === rootB && tokenA != null && tokenA == tokenB

    fun behind(sourceIndex: Int, modalIndex: Int, sourceOrder: Int, modalOrder: Int,
               sourceZ: Float, modalZ: Float): Boolean =
        sourceIndex >= 0 && sourceIndex < modalIndex &&
            sourceOrder >= 0 && sourceOrder < modalOrder &&
            sourceZ.isFinite() && modalZ.isFinite() && sourceZ <= modalZ

    fun ambiguous(previous: Any?, candidate: Any): Boolean = previous != null && previous !== candidate
}
