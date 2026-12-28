package com.ciallo.hyperbackground.hook.background.config

import android.content.Context
import android.os.ParcelFileDescriptor
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import com.ciallo.hyperbackground.background.config.BackgroundContract
import java.io.FileNotFoundException

/** Hook-process adapter; the shared configuration contract itself does not depend on Xposed. */
internal object HookBackgroundSource {
    fun query(context: Context?, requested: String): BackgroundContract.Source =
        BackgroundContract.query(
            HookRuntime.preferences(),
            HookRuntime.targetPackage ?: context?.packageName.orEmpty(),
            requested,
        )

    fun reportDiagnostic(message: String?) {
        if (message != null) HookRuntime.log(message)
    }
}

@Throws(FileNotFoundException::class)
internal fun BackgroundContract.Source.openFile(): ParcelFileDescriptor =
    HookRuntime.openRemoteFile(BackgroundContract.remoteMediaName(slot, random))