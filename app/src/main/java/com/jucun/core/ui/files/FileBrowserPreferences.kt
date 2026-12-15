package com.jucun.core.ui.files

import android.content.Context
import android.net.Uri

/**
 * 保存文件管理器授权过的根目录。
 *
 * 使用 SharedPreferences，避免修改现有 Room 数据库结构。
 */
object FileBrowserPreferences {

    private const val PREFS_NAME = "jucun_file_browser"
    private const val KEY_TREE_URI = "tree_uri"

    fun saveTreeUri(context: Context, uri: Uri) {
        context.getSharedPreferences(
            PREFS_NAME,
            Context.MODE_PRIVATE
        ).edit()
            .putString(KEY_TREE_URI, uri.toString())
            .apply()
    }

    fun getTreeUri(context: Context): Uri? {
        val value = context.getSharedPreferences(
            PREFS_NAME,
            Context.MODE_PRIVATE
        ).getString(KEY_TREE_URI, null)

        return value?.let {
            runCatching { Uri.parse(it) }.getOrNull()
        }
    }

    fun clearTreeUri(context: Context) {
        context.getSharedPreferences(
            PREFS_NAME,
            Context.MODE_PRIVATE
        ).edit()
            .remove(KEY_TREE_URI)
            .apply()
    }
}