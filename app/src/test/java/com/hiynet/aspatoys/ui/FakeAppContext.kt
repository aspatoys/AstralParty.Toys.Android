package com.hiynet.aspatoys.ui

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import java.io.File
import java.lang.reflect.Proxy

/** 只够 AppSettings / AppContainer 用的 Context：设置存在内存里，目录落在 [dir]。 */
internal class FakeAppContext(private val dir: File) : ContextWrapper(null as Context?) {
    private val stores = mutableMapOf<String, MutableMap<String, Any?>>()

    override fun getApplicationContext(): Context = this
    override fun getExternalFilesDir(type: String?): File = dir
    override fun getFilesDir(): File = dir
    override fun getCacheDir(): File = dir
    override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
        preferences(stores.getOrPut(name) { mutableMapOf() })

    private fun preferences(values: MutableMap<String, Any?>): SharedPreferences {
        lateinit var editor: SharedPreferences.Editor
        editor = proxy { name, args ->
            when {
                name.startsWith("put") -> { values[args[0] as String] = args[1]; editor }
                name == "remove" -> { values.remove(args[0]); editor }
                name == "commit" -> true
                name == "apply" -> null
                else -> editor
            }
        }
        return proxy { name, args ->
            when {
                name == "edit" -> editor
                name == "contains" -> args[0] in values
                name.startsWith("get") && args.size == 2 -> values.getOrDefault(args[0] as String, args[1])
                else -> null
            }
        }
    }

    private inline fun <reified T> proxy(crossinline call: (String, Array<Any?>) -> Any?): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, args ->
            call(method.name, args ?: emptyArray())
        } as T
}
