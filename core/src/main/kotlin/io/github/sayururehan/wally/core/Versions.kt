package io.github.sayururehan.wally.core

object Versions {
    private fun parts(v: String): List<Int>? =
        Regex("""^v?(\d+)\.(\d+)(?:\.(\d+))?$""").find(v.trim())
            ?.let { m -> m.groupValues.drop(1).map { it.ifEmpty { "0" }.toIntOrNull() ?: return null } }

    /** False when either version can't be read, so a stray tag never triggers an update. */
    fun isNewer(candidate: String, installed: String): Boolean {
        val a = parts(candidate) ?: return false
        val b = parts(installed) ?: return false
        return a.zip(b).firstOrNull { it.first != it.second }?.let { it.first > it.second } ?: false
    }
}
