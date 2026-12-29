package com.ciallo.hyperbackground.hook.targets.settings.home

import org.luckypray.dexkit.DexKitBridge
import java.lang.reflect.Field
import java.lang.reflect.Modifier

/** Some hosts shrink the public span-lookup getter, even though grid layout still uses the policy.
 * The public setter and two verified layout consumers must agree on the same instance field. */
internal object HomeGridLookup {
    private const val GRID = "androidx.recyclerview.widget.GridLayoutManager"
    private val int = Integer.TYPE

    internal fun <T> select(writers: Set<T>, sizes: Set<T>, indices: Set<T>): T? =
        writers.singleOrNull()?.takeIf { it in sizes && it in indices }

    private fun gridAndPolicy(loader: ClassLoader): Pair<Class<*>, Class<*>> {
        val grid = Class.forName(GRID, false, loader)
        // Stable AndroidX public parameter type (no private runtime member names).
        val policy = Class.forName(GRID + "\$SpanSizeLookup", false, loader)
        require(grid.classLoader === policy.classLoader)
        return grid to policy
    }

    fun discover(dex: DexKitBridge, loader: ClassLoader): String? = runCatching {
        val (grid, policy) = gridAndPolicy(loader)
        val setter = grid.getMethod("setSpanSizeLookup", policy)
        require(setter.declaringClass === grid && setter.returnType == Void.TYPE)
        val declared = dex.getMethodData(setter) ?: return null
        val writers = declared.usingFields.filter {
            it.usingType.name == "Write" && it.field.className == grid.name && it.field.typeName == policy.name
        }.map { it.field.name }.toSet()
        val sizeReads = mutableSetOf<String>()
        val indexReads = mutableSetOf<String>()
        val recycler = Class.forName("androidx.recyclerview.widget.RecyclerView\$Recycler", false, loader)
        val state = Class.forName("androidx.recyclerview.widget.RecyclerView\$State", false, loader)
        grid.declaredMethods.filter { !Modifier.isStatic(it.modifiers) && it.returnType == int &&
            it.parameterTypes.contentEquals(arrayOf(recycler,state,int)) }.forEach { method ->
            val data = dex.getMethodData(method) ?: return@forEach
            val fields = data.usingFields.filter { it.usingType.name == "Read" && it.field.className == grid.name &&
                it.field.typeName == policy.name }.map { it.field.name }
            if (data.invokes.any { it.className == policy.name && it.name == "getSpanSize" &&
                    it.returnTypeName == "int" && it.paramTypeNames == listOf("int") }) sizeReads.addAll(fields)
            // Do not key off AndroidX's private cached-index wrapper name. Its DEX must delegate
            // to the public span-index API on the same lookup owner.
            if (data.invokes.any { m -> m.className == policy.name && m.returnTypeName == "int" &&
                    m.paramTypeNames == listOf("int","int") && (m.name == "getSpanIndex" ||
                    m.invokes.any { it.className == policy.name && it.name == "getSpanIndex" &&
                        it.paramTypeNames == listOf("int","int") }) }) indexReads.addAll(fields)
        }
        select(writers,sizeReads,indexReads)
    }.getOrNull()

    fun restore(name: String, loader: ClassLoader): Field? = runCatching {
        val (grid,policy) = gridAndPolicy(loader)
        grid.getDeclaredField(name).apply {
            require(type === policy && !Modifier.isStatic(modifiers))
            isAccessible = true
        }
    }.getOrNull()
}
