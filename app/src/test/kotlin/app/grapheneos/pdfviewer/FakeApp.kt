package app.grapheneos.pdfviewer

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import java.io.File
import java.lang.reflect.Proxy

/** An app with [dir] for its files and every setting at its default, for tests without a phone. */
class FakeApp(private val dir: File) : Application() {
    override fun getFilesDir(): File = dir
    override fun getApplicationContext(): Context = this

    override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences = Proxy.newProxyInstance(
        SharedPreferences::class.java.classLoader, arrayOf(SharedPreferences::class.java)
    ) { _, method, args ->
        // Every getter is (key, default).
        if (method.name.startsWith("get") && args?.size == 2) args[1] else error("not in this test: ${method.name}")
    } as SharedPreferences
}
