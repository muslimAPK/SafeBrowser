package com.safebrowser.app

object Filter {
    // يطابق النطاق وكل نطاقاته الأب
    fun isBlocked(host: String, list: Set<String>): Boolean {
        val parts = host.lowercase().trimEnd('.').split('.')
        return parts.indices.any { parts.drop(it).joinToString(".") in list }
    }
}
