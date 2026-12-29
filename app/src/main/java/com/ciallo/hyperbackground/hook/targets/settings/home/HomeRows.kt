package com.ciallo.hyperbackground.hook.targets.settings.home

import android.view.View
import com.ciallo.hyperbackground.hook.runtime.discovery.VerifiedMethodCache
import com.ciallo.hyperbackground.hook.targets.settings.SettingsHeaderBinding
import org.luckypray.dexkit.DexKitBridge
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * Native adapter contract from the Settings APK: the base adapter returns List.size() from
 * getItemCount(), and reads the SAME List in getItemId(position). getItemId is a Header hash,
 * not the resource ID. Locate that List instead of depending on an optional/private typed getter.
 */
internal class HomeRows(val base: Field, private val entries: Field, val bind: Method,
    val itemView: Field, val count: Method, val type: Method, val model: SettingsHeaderBinding,
    val spanLookup: Field?) {
    fun modelAt(baseAdapter: Any, position: Int): Any? =
        (entries.get(baseAdapter) as? List<*>)?.getOrNull(position)?.takeIf(model.model::isInstance)

    companion object {
        private val int = Integer.TYPE
        fun resolve(proxy: Any, loader: ClassLoader, apkPath: String,
                    model: SettingsHeaderBinding, accept: (HomeRows) -> Unit) {
            val owner = proxy.javaClass
            val adapter = Class.forName("androidx.recyclerview.widget.RecyclerView\$Adapter", false, loader)
            val holder = Class.forName("androidx.recyclerview.widget.RecyclerView\$ViewHolder", false, loader)
            fun issue(stage: String) = SettingsHomeGridHook.route(stage)
            if (!adapter.isAssignableFrom(owner) || Class.forName(model.model.name,false,loader) !== model.model) {
                issue("proxy_loader_mismatch"); return
            }
            val candidates = owner.declaredFields.filter {
                !Modifier.isStatic(it.modifiers) && adapter.isAssignableFrom(it.type)
            }.mapNotNull { field -> runCatching { field.isAccessible=true; field to field.get(proxy) }.getOrNull() }
                .filter { (_,v) -> v != null && adapter.isInstance(v) && v !== proxy }
            val (baseField, baseObject) = candidates.singleOrNull() ?: run { issue("proxy_base_not_unique"); return }
            val base = baseObject ?: return
            val baseClass = base.javaClass
            val count = adapter.getMethod("getItemCount")
            val baseCount = baseClass.getMethod(count.name)
            val baseId = baseClass.getMethod("getItemId", int)
            val bind = owner.getMethod("onBindViewHolder",holder,int).apply { isAccessible=true }
            require(bind.declaringClass === owner && bind.returnType == Void.TYPE)
            require(baseCount.returnType == int && baseId.returnType == java.lang.Long.TYPE)
            fun fieldValid(field: Field): Boolean = runCatching {
                !Modifier.isStatic(field.modifiers) && List::class.java.isAssignableFrom(field.type) &&
                    field.declaringClass.isAssignableFrom(baseClass) &&
                    (field.get(base) as? List<*>)?.let { native ->
                        native.size == count.invoke(base) && native.all(model.model::isInstance)
                    } == true
            }.getOrDefault(false)
            issue("proxy_discovery_started")
            VerifiedMethodCache.resolveNames("settings-home-grid-proxy-v4", { true }, { names -> runCatching {
                require(names.size == 6 && names[0] == owner.name && names[1] == baseClass.name && names[4] == bind.name)
                val definingClass = Class.forName(names[2],false,loader)
                val field=definingClass.getDeclaredField(names[3]).apply { isAccessible=true }
                require(fieldValid(field))
                val view = holder.getField("itemView"); require(view.type === View::class.java)
                HomeRows(baseField,field,bind,view,count,adapter.getMethod("getItemViewType", int),model,
                    if (names[5] == "-") null else requireNotNull(HomeGridLookup.restore(names[5],loader)))
            }.onFailure { issue("proxy_reflection_"+it.javaClass.simpleName) }.getOrNull() }, {
                runCatching {
                    System.loadLibrary("dexkit")
                    // Directly read the Settings APK for this verified Settings fragment, rather than
                    // the loader class index whose class-method enumeration omitted the inner getter.
                    DexKitBridge.create(apkPath).use { dex ->
                        val countData = dex.getMethodData(baseCount)
                            ?: run { issue("proxy_count_dex_missing"); return@use null }
                        val idData = dex.getMethodData(baseId)
                            ?: run { issue("proxy_id_dex_missing"); return@use null }
                        fun lists(m: org.luckypray.dexkit.result.MethodData) =
                            m.usingFields.filter { it.usingType.name == "Read" && it.field.typeName == "java.util.List" }
                                .map { it.field }.distinctBy { it.descriptor }
                        val inId = lists(idData).map { it.descriptor }.toSet()
                        val member = lists(countData).singleOrNull { it.descriptor in inId }
                            ?: run { issue("proxy_header_list_not_unique"); return@use null }
                        if (!countData.invokes.any { it.name == "size" && it.className == "java.util.List" } ||
                            !idData.invokes.any { it.name == "get" && it.className == "java.util.List" }) {
                            issue("proxy_list_access_not_verified"); return@use null
                        }
                        val entries = member.getFieldInstance(loader).apply { isAccessible=true }
                        issue("proxy_model_verified")
                        // A native group getter reads the actual Header groupId and the same base adapter.
                        val groupCandidates = owner.declaredMethods.filter { method ->
                            !Modifier.isStatic(method.modifiers) && method.returnType == int &&
                                method.parameterTypes.contentEquals(arrayOf(int))
                        }.mapNotNull { dex.getMethodData(it) }
                        val grouping = groupCandidates.singleOrNull { m ->
                            m.usingFields.any { it.field.className == model.model.name && it.field.name == model.group.name } &&
                                m.usingFields.any { it.field.className == owner.name && it.field.name == baseField.name }
                        } ?: run { issue("proxy_group_method_not_unique"); return@use null }
                        val groupMaps = grouping.usingFields.filter { it.field.className == owner.name &&
                            it.field.typeName in setOf("java.util.HashMap","java.util.Map","java.util.List") }
                            .map { it.field.descriptor }.toSet()
                        issue("proxy_group_verified")
                        val binding = dex.getMethodData(bind)
                            ?: run { issue("proxy_bind_dex_missing"); return@use null }
                        if (!binding.usingFields.any { it.field.name == baseField.name && it.field.className == owner.name } ||
                            !binding.invokes.any { it.className == adapter.name && it.name == bind.name } ||
                            groupMaps.size != 1 || binding.usingFields.none { it.field.descriptor in groupMaps }) {
                            issue("proxy_bind_not_verified"); return@use null
                        }
                        issue("proxy_bind_verified")
                        val lookup = HomeGridLookup.discover(dex,loader)
                        issue(if (lookup != null) "grid_span_policy_verified" else "grid_span_policy_unverified")
                        listOf(owner.name,baseClass.name,entries.declaringClass.name,entries.name,bind.name,lookup ?: "-")
                    }
                }.onFailure { issue("proxy_dex_exception_"+it.javaClass.simpleName) }.getOrNull()
            }, accept)
        }
    }
}
