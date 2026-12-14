package com.christmasportal.snowdoor.content

import android.content.Context
import android.util.Log
import java.io.File
import java.util.concurrent.Executors

// Only application events and counts. The private file rotates at 48 KiB, never stores scans.
internal class WinterJournal(context: Context) {
    private val path = File(context.filesDir,"winter.log")
    fun write(line: String) {
        Log.i("SnowRoom",line)
        val event = "${System.currentTimeMillis()} $line\n"
        writer.execute {
            try {
                if (path.length()>49152) path.writeText(path.readLines().takeLast(120).joinToString("\n",postfix="\n"))
                path.appendText(event)
            } catch (e: java.io.IOException) { Log.w("SnowRoom","Journal unavailable") }
        }
    }
    companion object { private val writer = Executors.newSingleThreadExecutor() }
}
