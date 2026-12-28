package com.ciallo.hyperbackground.hook.targets.settings.device

import android.content.Context
import android.os.Parcelable
import com.ciallo.hyperbackground.hook.runtime.discovery.VerifiedMethodCache
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.result.MethodData
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** Fields belong to the adapter's local display model only. Never inspect framework identifiers,
 * telephony state, or host settings to discover profile labels. */
internal class DeviceProfileBinding(val setRows: Method, val bind: Method, val rows: Field, val kind: Field,
    val index: Field, val key: Field, val title: Field, val value: Field, val rear: Field, val front: Field) {
    companion object {
        fun install(loader: ClassLoader, ready: (DeviceProfileBinding) -> Unit) {
            VerifiedMethodCache.resolveNames("settings-device-profile-v2", { true }, { restore(it, loader) }, {
                System.loadLibrary("dexkit")
                DexKitBridge.create(loader, false).use { discover(it, loader) }
            }, ready)
        }

        private fun restore(n: List<String>, l: ClassLoader): DeviceProfileBinding? = runCatching {
            require(n.size == 13)
            val adapter = Class.forName(n[0], false, l)
            val model = Class.forName(n[1], false, l)
            val holder = Class.forName(n[2], false, l)
            require(adapter.classLoader === model.classLoader && holder.classLoader === model.classLoader &&
                Parcelable::class.java.isAssignableFrom(model))
            val array = java.lang.reflect.Array.newInstance(model, 0).javaClass
            val set = adapter.getDeclaredMethod(n[3], array)
            val bind = adapter.getDeclaredMethod(n[4], holder, Int::class.javaPrimitiveType)
            require(!bind.isBridge && listOf(set, bind).all { it.returnType == Void.TYPE && !Modifier.isStatic(it.modifiers) })
            fun field(owner: Class<*>, name: String, expect: Class<*>) = owner.getDeclaredField(name).apply {
                require(type === expect && !Modifier.isStatic(modifiers)); isAccessible = true
            }
            require(n.drop(7).distinct().size == 6)
            DeviceProfileBinding(set, bind, field(adapter,n[5],array), field(adapter,n[6],Integer.TYPE),
                field(model,n[7],Integer.TYPE), field(model,n[8],String::class.java), field(model,n[9],String::class.java),
                field(model,n[10],String::class.java), field(model,n[11],String::class.java), field(model,n[12],String::class.java))
        }.getOrNull()

        private fun discover(b: DexKitBridge, l: ClassLoader): List<String>? {
            // Native key routing and direction adjustment uniquely identify binding, even if the
            // adapter, model and RecyclerView overloads were all renamed.
            val bind = b.findMethod(FindMethod.create().searchPackages("com.android.settings").matcher {
                usingEqStrings("Android security patch", "miui_version", "bo"); returnType("void")
            }).singleOrNull { it.paramTypeNames.size == 2 && it.paramTypeNames.last() == "int" &&
                it.invokes.any { m -> m.className == "android.widget.TextView" && m.name == "setTextDirection" } } ?: return null
            val owner = bind.getClassInstance(l)
            val data = b.getClassData(owner) ?: return null
            val fields = bind.usingFields.map { it.field }.filter { it.className == owner.name }.distinctBy { it.descriptor }
            val array = fields.singleOrNull { it.getTypeInstance(l).isArray && Parcelable::class.java
                .isAssignableFrom(it.getTypeInstance(l).componentType) } ?: return null
            val kind = fields.singleOrNull { it.typeName == "int" } ?: return null
            val model = array.getTypeInstance(l).componentType ?: return null
            val set = data.methods.singleOrNull { m -> m.returnTypeName == "void" && m.paramTypeNames == listOf(array.typeName) &&
                m.usingFields.any { it.usingType.name == "Write" && it.field.descriptor == array.descriptor } &&
                m.invokes.any { it.paramTypeNames.isEmpty() && it.returnTypeName == "void" } } ?: return null
            fun getter(m: MethodData) = m.usingFields.filter { it.usingType.name == "Read" && it.field.className == model.name }
                .singleOrNull()?.field?.takeIf { m.paramTypeNames.isEmpty() && m.invokes.isEmpty() }
            val itemType = data.methods.singleOrNull { m -> m.paramTypeNames == listOf("int") && m.returnTypeName == "int" &&
                m.usingFields.any { it.field.descriptor == array.descriptor } && m.invokes.size == 1 &&
                m.invokes.single().className == model.name && m.invokes.single().returnTypeName == "int" } ?: return null
            val index = getter(itemType.invokes.single()) ?: return null
            val formatter = data.methods.singleOrNull { m -> m.paramTypeNames == listOf("int","int") &&
                m.returnTypeName == "java.lang.String" && " {2,}" in m.usingStrings &&
                m.invokes.any { it.className == "java.lang.String" && it.name == "replaceAll" } } ?: return null
            val values = formatter.invokes.filter { it.className == model.name }.mapNotNull(::getter)
                .distinctBy { it.descriptor }
            if (values.size != 3) return null
            val ctor = model.getDeclaredConstructor(String::class.java, String::class.java)
            val args = b.getMethodData(ctor)?.usingFields?.filter { it.field.className == model.name && it.usingType.name == "Write" }
                ?.map { it.field }?.distinctBy { it.descriptor } ?: return null
            if (args.size != 2) return null
            val value = args.singleOrNull { a -> values.any { it.descriptor == a.descriptor } } ?: return null
            val title = args.single { it.descriptor != value.descriptor }
            // Firmware detail populates precisely label, value, type and preference key.
            val software = b.findMethod(FindMethod.create().searchPackages("com.android.settings").matcher {
                usingEqStrings("firmware_version","miui_version","device_opcust_version")
            }).singleOrNull { m -> m.invokes.any { it.className == model.name } } ?: return null
            val key = software.invokes.filter { it.className == model.name && it.paramTypeNames == listOf("java.lang.String") &&
                it.returnTypeName == "void" && it.invokes.isEmpty() }
                .mapNotNull { m -> m.usingFields.singleOrNull { it.usingType.name == "Write" }?.field }
                .filter { it.typeName == "java.lang.String" && it.descriptor != value.descriptor && it.descriptor != title.descriptor }
                .distinctBy { it.descriptor }.singleOrNull() ?: return null

            // Identify camera direction from the actual pure formatter on fresh, synthetic data:
            // native display is FRONT + newline + REAR. No reflection order or user data is used.
            // Refuse to invoke unfamiliar code; only the audited formatter and trivial getters.
            if (formatter.usingFields.any { it.field.descriptor != array.descriptor || it.usingType.name != "Read" } ||
                formatter.invokes.any { it.className != model.name && it.className !in setOf("java.lang.StringBuilder",
                    "java.lang.String","android.text.TextUtils") }) return null
            val construct = owner.getDeclaredConstructor(Context::class.java)
            val constructor = b.getMethodData(construct) ?: return null
            if (constructor.invokes.any { it.name != "<init>" || it.className !in setOf(owner.superclass.name, "java.util.ArrayList") } ||
                constructor.usingFields.any { it.field.className != owner.name || it.usingType.name != "Write" }) return null
            val modelCtor = model.getDeclaredConstructor()
            if (b.getMethodData(modelCtor)?.invokes?.all { it.className == "java.lang.Object" && it.name == "<init>" } != true) return null
            val instance = modelCtor.newInstance()
            val fakeAdapter = construct.newInstance(null as Context?)
            val sample = java.lang.reflect.Array.newInstance(model,1)
            java.lang.reflect.Array.set(sample,0,instance)
            array.getFieldInstance(l).apply { isAccessible = true }.set(fakeAdapter,sample)
            val parts = values.filter { it.descriptor != value.descriptor }
            val markers = parts.mapIndexed { i, f -> ("hb_" + i).also { token ->
                f.getFieldInstance(l).apply { isAccessible = true }.set(instance,token)
            } }
            val format = formatter.getMethodInstance(l).apply { isAccessible = true }
            val result = (format.invoke(fakeAdapter,0,2) as? String)?.split('\n') ?: return null
            if (result.size != 2 || result.toSet() != markers.toSet()) return null
            val front = parts[markers.indexOf(result[0])]
            val rear = parts[markers.indexOf(result[1])]
            return listOf(owner.name, model.name, bind.getMethodInstance(l).parameterTypes[0].name,
                set.name, bind.name, array.name, kind.name, index.name, key.name, title.name, value.name, rear.name, front.name)
        }
    }
}
