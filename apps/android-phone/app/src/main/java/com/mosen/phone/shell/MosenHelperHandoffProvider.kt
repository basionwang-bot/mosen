package com.mosen.phone.shell

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process
import android.util.Log

/**
 * Receives the [IMosenShell] Binder from the UID 2000 helper process.
 * Strictly rejects any caller whose Binder UID is not [Process.SHELL_UID] (2000).
 */
class MosenHelperHandoffProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        if (method != MosenHelperMain.METHOD_ATTACH) {
            return rejected("Unsupported method: $method")
        }
        val callingUid = Binder.getCallingUid()
        if (callingUid != Process.SHELL_UID) {
            Log.w(TAG, "Rejected shell handoff from non-shell UID $callingUid")
            return rejected("Unauthorized calling UID $callingUid")
        }
        val binder = extras?.getBinder(MosenHelperMain.KEY_BINDER)
            ?: return rejected("Missing shell binder.")
        val helper = IMosenShell.Stub.asInterface(binder)
            ?: return rejected("Invalid IMosenShell binder.")
        val identity = runCatching { helper.identity() }.getOrNull()
        if (identity == null || identity.size < 2 || identity[0] != Process.SHELL_UID) {
            return rejected("Helper identity check failed.")
        }

        val appToken = ShellHelperClient.attachHelper(helper, pid = identity[1])
        Log.i(TAG, "Attached UID 2000 shell helper (pid=${identity[1]})")
        return Bundle().apply {
            putBoolean(MosenHelperMain.KEY_ACCEPTED, true)
            putBinder(MosenHelperMain.KEY_TOKEN, appToken)
        }
    }

    private fun rejected(reason: String) = Bundle().apply {
        putBoolean(MosenHelperMain.KEY_ACCEPTED, false)
        putString(MosenHelperMain.KEY_REASON, reason)
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = 0

    companion object {
        private const val TAG = "MosenHelperHandoff"
    }
}
