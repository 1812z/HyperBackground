package com.ciallo.hyperbackground.hook.background.surface

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import com.ciallo.hyperbackground.R
import com.ciallo.hyperbackground.hook.targets.contacts.dialpad.DialpadBackdropView
import com.ciallo.hyperbackground.hook.runtime.bridge.getAdditionalInstanceField
import java.util.IdentityHashMap

// 解析 Miuix / 框架层的资源 id（如 search_mask）。这些 id 定义在 miuix appcompat 库里，运行期在
// 联系人进程内以其包名注册，用 getIdentifier 查询；查不到返回 0。
internal fun resolveFrameworkId(activity: Activity, name: String): Int {
    return try {
        val id = activity.resources.getIdentifier(name, "id", activity.packageName)
        if (id != 0) id else activity.resources.getIdentifier(name, "id", "android")
    } catch (_: Throwable) {
        0
    }
}

// 递归遍历：enabled 时把采样为「不透明中性色（黑/白/灰）」的背景替换为透明占位（清前把原背景存到
// 该 View 的 Xposed 附加字段以便还原），disabled 时还原。只处理不透明中性色，半透明卡片/渐变遮罩
// （如 #b3000000 输入框、#80ffffff 渐变、#cc000000）不动，保留其层次；全透明背景（#0）本就不挡，跳过。
// contentRoot 是 android.R.id.content 本身——它是内容层实底，透明化会让整页失去底色、动画时穿透，
// 故跳过其自身背景，只清它内部的列表条目/容器等中间层。
// skip 是拨号盘背景板 dialer_background_view——由 setAlpha 专门处理，跳过其自身及整棵子树，
// 避免其 9-patch 背景被清成透明导致透明度滑块失效。
// 关键：用透明 ColorDrawable 占位而非 setBackground(null)——列表条目随 RecyclerView 复用滚动，
// 若清成 null 会失去覆盖整块区域的背景，硬件加速脏区重绘无法擦除上一帧内容而留下残影/拖拽；
// 保留一个铺满的透明背景即可让绘制系统正常重绘，同时背景仍透出。
internal fun adaptOpaqueSurfaces(view: View?, enabled: Boolean, contentRoot: View?, skip: View?) {
    if (view == null || view === skip ||
        view.getAdditionalInstanceField(DialpadBackdropView.OWNED_VIEW_FIELD) == true ||
        isTransientPopup(view)) return
    if (com.ciallo.hyperbackground.hook.targets.contacts.BusinessHallTabs.owns(view)) return
    if (view !== contentRoot && !com.ciallo.hyperbackground.hook.targets.messaging.MmsVerificationCards.owns(view)) {
        try {
            if (enabled) {
                val bg = view.background
                if (bg != null && isOpaqueNeutralSurface(bg)) {
                    makeTransparent(bg)
                }
            } else {
                restoreTransparent(view.background)
            }
        } catch (_: Throwable) {
        }
    }
    if (view is ViewGroup) {
        for (i in 0 until view.childCount) {
            adaptOpaqueSurfaces(view.getChildAt(i), enabled, contentRoot, skip)
        }
    }
}

// StickyRecyclerHeadersDecoration 将字母分组标题缓存为独立 View，直接绘制到
// BaseRecyclerView 的 Canvas；它不是列表子 View，常规递归和 setBackground 回调都找不到。

// 把 drawable 设为完全透明：给 StateListDrawable 的所有状态、LayerDrawable 的所有层都套上
// colorFilter。只设当前状态的 colorFilter/alpha 会在状态切换后失效（滑动时 pressed 态显示原色）。
private val transparentFilter = android.graphics.PorterDuffColorFilter(
    0, android.graphics.PorterDuff.Mode.SRC_OUT)

internal fun makeTransparent(bg: android.graphics.drawable.Drawable) {
    try {
        bg.mutate().colorFilter = transparentFilter
        when (bg) {
            is android.graphics.drawable.StateListDrawable -> {
                for (i in 0 until bg.stateCount) {
                    bg.getStateDrawable(i)?.let { makeTransparent(it) }
                }
            }
            is android.graphics.drawable.LayerDrawable -> {
                for (i in 0 until bg.numberOfLayers) {
                    bg.getDrawable(i)?.let { makeTransparent(it) }
                }
            }
        }
    } catch (_: Throwable) {
    }
}

private fun restoreTransparent(bg: android.graphics.drawable.Drawable?) {
    if (bg == null) return
    try {
        bg.mutate().clearColorFilter()
        when (bg) {
            is android.graphics.drawable.StateListDrawable -> {
                for (i in 0 until bg.stateCount) {
                    restoreTransparent(bg.getStateDrawable(i))
                }
            }
            is android.graphics.drawable.LayerDrawable -> {
                for (i in 0 until bg.numberOfLayers) {
                    restoreTransparent(bg.getDrawable(i))
                }
            }
        }
    } catch (_: Throwable) {
    }
}

internal fun findActivity(ctx: android.content.Context?): Activity? {
    var c = ctx
    var depth = 0
    while (c is android.content.ContextWrapper && depth < 10) {
        if (c is Activity) return c
        c = c.baseContext
        depth++
    }
    return null
}

internal fun isDescendant(child: View, ancestor: View): Boolean {
    var v: View? = child
    while (v != null) {
        if (v === ancestor) return true
        v = v.parent as? View
    }
    return false
}

// 缓存联系人进程内 drawable 采样色，避免同一次扫描内对同一 ConstantState 反复创建 8x8 bitmap。
internal val sampledSurfaceColors = IdentityHashMap<Drawable.ConstantState, Int>()

// 背景采样为完全不透明（alpha=255）且中性（R≈G≈B，无明显色相）：黑 / 白 / 灰。
// ColorDrawable 直接读色；其它（GradientDrawable/StateListDrawable/LayerDrawable/9-patch）
// 渲染 COPY 到 8x8 bitmap 采其合成色，绝不改动原 drawable。
internal fun isOpaqueNeutralSurface(bg: Drawable?): Boolean {
    if (bg == null) return false
    val color: Int
    if (bg is ColorDrawable) {
        color = bg.color
    } else {
        val state = bg.constantState
        val cached = if (state == null) null else sampledSurfaceColors[state]
        if (cached != null) {
            color = cached
        } else {
            try {
                if (state == null) return false
                val copy = state.newDrawable().mutate()
                val bmp = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bmp)
                copy.setBounds(0, 0, 8, 8)
                copy.draw(canvas)
                color = bmp.getPixel(4, 4)
                bmp.recycle()
                sampledSurfaceColors[state] = color
            } catch (_: Throwable) {
                return false
            }
        }
    }
    if (Color.alpha(color) != 255) return false
    val r = Color.red(color)
    val g = Color.green(color)
    val b = Color.blue(color)
    return maxOf(r, maxOf(g, b)) - minOf(r, minOf(g, b)) <= 24
}

internal fun resolveId(activity: Activity, name: String): Int {
    return try {
        activity.resources.getIdentifier(name, "id", activity.packageName)
    } catch (_: Throwable) {
        0
    }
}
