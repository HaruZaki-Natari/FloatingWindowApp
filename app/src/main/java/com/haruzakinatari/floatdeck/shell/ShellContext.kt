package com.haruzakinatari.floatdeck.shell

import android.content.AttributionSource
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.os.Process
import androidx.annotation.RequiresApi

/**
 * The Shizuku process has no real app context. System services check that the package name belongs
 * to the calling uid, so present ourselves as the shell package.
 */
internal class ShellContext(base: Context) : ContextWrapper(base) {

    override fun getPackageName(): String = SHELL_PACKAGE

    override fun getOpPackageName(): String = SHELL_PACKAGE

    @RequiresApi(Build.VERSION_CODES.S)
    override fun getAttributionSource(): AttributionSource =
        AttributionSource.Builder(Process.myUid()).setPackageName(SHELL_PACKAGE).build()

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    override fun getDeviceId(): Int = Context.DEVICE_ID_DEFAULT

    override fun getApplicationContext(): Context = this

    private companion object {
        const val SHELL_PACKAGE = "com.android.shell"
    }
}
