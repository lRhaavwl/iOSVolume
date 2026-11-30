package com.drdisagree.glasslayer.xposed.hook
import android.util.Log
import java.lang.reflect.Method
object HookEnv {
    fun findClass(name: String): Class<*>? = runCatching { Class.forName(name) }.getOrNull()
    fun log(message: String, throwable: Throwable? = null) { Log.w("iOSVolume", message, throwable) }
}
object Guard {
    inline fun <T> run(tag: String, fallback: T, block: () -> T): T = try { block() } catch (e: Throwable) { HookEnv.log(tag, e); fallback }
}
fun Class<*>.findMethod(name: String, predicate: (Method) -> Boolean = { true }): Method? {
    var current: Class<*>? = this
    while (current != null) {
        current.declaredMethods.firstOrNull { it.name == name && predicate(it) }?.let { it.isAccessible = true; return it }
        current = current.superclass
    }
    return null
}