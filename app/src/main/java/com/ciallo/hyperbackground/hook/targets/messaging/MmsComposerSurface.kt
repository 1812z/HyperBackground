package com.ciallo.hyperbackground.hook.targets.messaging

import android.app.Activity
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.Drawable
import android.view.View
import android.widget.FrameLayout
import com.ciallo.hyperbackground.hook.background.layer.LayerSession
import com.ciallo.hyperbackground.hook.background.layer.MMS_CHAT_SESSION
import com.ciallo.hyperbackground.hook.background.surface.findActivity
import com.ciallo.hyperbackground.hook.background.surface.isDescendant
import com.ciallo.hyperbackground.hook.background.surface.resolveId
import com.ciallo.hyperbackground.hook.runtime.bridge.getAdditionalInstanceField

/** The composer includes message_edit_bottom_panel (bottom_panel) with one rectangular
 * theme fill. The input field and attachment/send controls have their own backgrounds. */
internal object MmsComposerSurface {
    // All three verified XMLs include the same message_edit_bottom_panel.
    private val activities=setOf(
        "com.android.mms.ui.activity.phone.activity.NewMessageActivity",
        "com.android.mms.ui.activity.phone.activity.SingleRecipientConversationActivity",
        "com.android.mms.ui.activity.phone.activity.MultipleRecipientsConversationActivityPhone",
    )
    fun apply(activity:Activity) {
        if(activity.javaClass.name !in activities)return
        val id=resolveId(activity,"bottom_panel")
        if(id!=0) activity.findViewById<View>(id)?.let { clear(activity,it) }
    }
    fun onBackgroundChanged(v:View):Boolean {
        if(v !is FrameLayout || v.id == View.NO_ID)return false
        val activity=findActivity(v.context) ?: return false
        if(activity.javaClass.name !in activities)return false
        if (!isComposer(activity,v)) return false
        clear(activity,v)
        return true
    }
    private fun clear(activity:Activity,v:View) {
        val session=activity.getAdditionalInstanceField(MMS_CHAT_SESSION) as? LayerSession ?: return
        if(!isComposer(activity,v)) return
        val bg=v.background ?: return
        if(!neutralPanel(bg))return
        val start=v.paddingStart;val top=v.paddingTop;val end=v.paddingEnd;val bottom=v.paddingBottom
        session.clear(v)
        if(v.paddingStart!=start || v.paddingEnd!=end || v.paddingTop!=top || v.paddingBottom!=bottom)
            v.setPaddingRelative(start,top,end,bottom)
    }
    private fun isComposer(activity: Activity, v: View): Boolean {
        // message_edit_bottom_panel is a FrameLayout hosting the native composer layout.
        // This checks only container identity, not message content or controls.
        if(v !is FrameLayout || activity.packageName != "com.android.mms") return false
        val panelId = resolveId(activity, "bottom_panel")
        val contentId = resolveId(activity, "msg_content")
        if (panelId == 0 || contentId == 0 || v.id != panelId) return false
        val container = activity.findViewById<View>(contentId) ?: return false
        return v !== container && isDescendant(v,container)
    }
    private fun neutralPanel(bg:Drawable):Boolean {
        val one=if(bg is LayerDrawable) {
            if(bg.numberOfLayers!=1 || bg.isStateful)return false
            bg.getDrawable(0)
        } else bg
        val color=when(one) {
            is ColorDrawable -> one.color
            is GradientDrawable -> {
                if(one.shape!=GradientDrawable.RECTANGLE || one.isStateful ||
                    one.cornerRadius>0f || one.cornerRadii?.any { it>0f }==true)return false
                one.color?.defaultColor ?:return false
            }
            else -> return false
        }
        val r=color ushr 16 and 255;val g=color ushr 8 and 255;val b=color and 255
        return color ushr 24>0 && maxOf(r,g,b)-minOf(r,g,b)<=20
    }
}
