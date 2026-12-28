package com.ciallo.hyperbackground.hook.targets.settings

import android.app.Activity
import android.content.Intent
import android.content.res.Resources
import android.os.Parcelable
import android.os.Parcel
import com.ciallo.hyperbackground.hook.runtime.discovery.VerifiedMethodCache
import org.luckypray.dexkit.DexKitBridge
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** The original header is not android.preference.PreferenceActivity.Header. Discover the
 * exact parcelable model mutated during list filtering and keep its five fields as one plan. */
internal class SettingsHeaderBinding(val update: Method, val model: Class<*>, val id: Field,
    val title: Field, val icon: Field, val intent: Field, val group: Field) {
    companion object {
        fun install(host: Class<*>, loader: ClassLoader, receive: (SettingsHeaderBinding) -> Unit) {
            if (!Activity::class.java.isAssignableFrom(host)) return
            VerifiedMethodCache.resolveNames("settings-header-plan-v1", { true }, { names -> runCatching {
                require(names.size == 7 && names.drop(2).distinct().size == 5)
                val method = host.getDeclaredMethod(names[0], List::class.java)
                require(method.returnType == Void.TYPE && !Modifier.isStatic(method.modifiers))
                val model = Class.forName(names[1], false, loader)
                require(model.classLoader === host.classLoader && Parcelable::class.java.isAssignableFrom(model))
                model.getDeclaredConstructor()
                val fields = names.drop(2).map { model.getDeclaredField(it).apply {
                    require(!Modifier.isStatic(modifiers) && !Modifier.isFinal(modifiers)); isAccessible = true
                } }
                require(fields.map { it.type } == listOf(Long::class.javaPrimitiveType, CharSequence::class.java,
                    Int::class.javaPrimitiveType, Intent::class.java, Int::class.javaPrimitiveType))
                SettingsHeaderBinding(method, model, fields[0], fields[1], fields[2], fields[3], fields[4])
            }.getOrNull() }, {
                System.loadLibrary("dexkit")
                DexKitBridge.create(loader, false).use { b ->
                    val update = b.getClassData(host)?.methods?.singleOrNull { m ->
                        m.paramTypeNames == listOf("java.util.List") && m.returnTypeName == "void" &&
                        "the tele UI does not exist" in m.usingStrings && m.invokes.any { it.className == "java.util.List" && it.name == "remove" }
                    } ?: return@use null
                    val touches = update.usingFields
                    val titles = touches.filter { it.usingType.name == "Write" && it.field.typeName == "java.lang.CharSequence" }
                        .map { it.field }.distinctBy { it.descriptor }
                    val title = titles.singleOrNull() ?: return@use null
                    val model = title.getClassInstance(loader)
                    if (!Parcelable::class.java.isAssignableFrom(model)) return@use null
                    val data = b.getClassData(model) ?: return@use null
                    val used = touches.filter { it.field.className == model.name }
                    fun unique(type: String) = used.filter { it.field.typeName == type }.map { it.field }
                        .distinctBy { it.descriptor }.singleOrNull()
                    val id = unique("long") ?: return@use null
                    val intent = unique("android.content.Intent") ?: return@use null
                    val getter = data.methods.singleOrNull { m -> m.paramTypeNames == listOf(Resources::class.java.name) &&
                        m.returnTypeName == "java.lang.CharSequence" && m.usingFields.any { it.field.descriptor == title.descriptor } &&
                        m.invokes.any { it.className == Resources::class.java.name && it.name == "getText" } } ?: return@use null
                    val titleId = getter.usingFields.map { it.field }.singleOrNull { it.typeName == "int" && it.className == model.name } ?: return@use null
                    val parcel = data.methods.singleOrNull { it.name == "writeToParcel" && it.paramTypeNames == listOf(Parcel::class.java.name, "int") }
                        ?.usingFields?.map { it.field.descriptor }?.toSet() ?: return@use null
                    val icon = used.filter { it.usingType.name == "Write" && it.field.typeName == "int" &&
                        it.field.descriptor != titleId.descriptor && it.field.descriptor in parcel }.map { it.field }
                        .distinctBy { it.descriptor }.singleOrNull() ?: return@use null
                    val group = used.filter { it.usingType.name == "Read" && it.field.typeName == "int" &&
                        it.field.descriptor !in parcel }.map { it.field }.distinctBy { it.descriptor }.singleOrNull() ?: return@use null
                    listOf(update.name, model.name, id.name, title.name, icon.name, intent.name, group.name)
                }
            }, receive)
        }
    }
}
