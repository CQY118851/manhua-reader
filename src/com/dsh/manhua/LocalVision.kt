package com.dsh.manhua

import android.app.AlertDialog
import android.content.Context
import android.os.Build
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 本地视觉模型（MiniCPM-V 4.7 1B）调用器。
 * 运行时和模型权重都作为 APK 的 lib/arm64-v8a 文件打包，安装时由系统解压到 nativeLibraryDir。
 * 模型权重不是可执行 ELF，但 Android 仍会把它们当作 native 文件解压，正好避免首次启动复制 1.8GB。
 */
object LocalVision {
    private const val TAG = "LocalVision"
    private const val RUNTIME_LIB = "libllama_mtmd_cli.so"
    private const val MODEL_LIB = "libmcpm_v47_1b_q4km.so"
    private const val MMPROJ_LIB = "libmcpm_v47_mmproj_f16.so"
    private const val TEST_ASSET = "vision-test.png"
    private const val TEST_PROMPT = "请逐字读出图中所有可见文字，只输出文字，不要解释。"
    private const val TEST_MAX_TOKENS = 128
    private const val TEST_IMAGE_TOKENS = 256
    private const val TEST_TIMEOUT_MS = 15 * 60 * 1000L
    private const val CONF_CORES = "visionCores"

    data class RunResult(val ok: Boolean, val text: String, val seconds: Double)

    private fun nativeDir(a: Context): File = File(a.applicationInfo.nativeLibraryDir)
    private fun runtime(a: Context): File = File(nativeDir(a), RUNTIME_LIB)
    private fun model(a: Context): File = File(nativeDir(a), MODEL_LIB)
    private fun mmproj(a: Context): File = File(nativeDir(a), MMPROJ_LIB)

    @JvmStatic
    fun available(a: Context): Boolean {
        return try {
            runtime(a).isFile && model(a).isFile && mmproj(a).isFile
        } catch (e: Exception) {
            false
        }
    }

    @JvmStatic
    fun statusText(a: Context): String {
        if (!available(a)) return "未找到内嵌的运行时/模型文件"
        val m = model(a).length() / 1024 / 1024
        val p = mmproj(a).length() / 1024 / 1024
        return "MiniCPM-V 4.7 1B 已内嵌（模型 ${m}MB + 视觉投影 ${p}MB）"
    }

    @JvmStatic
    fun configuredCores(a: Context): Int {
        val max = try {
            Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        } catch (e: Exception) { 1 }
        val def = if (max >= 6) 6 else max
        val act = a as? MainActivity ?: return def
        return try {
            act.store.conf().optInt(CONF_CORES, def).coerceIn(1, max)
        } catch (e: Exception) { def }
    }

    @JvmStatic
    fun chooseCores(a: MainActivity) {
        val max = try {
            Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        } catch (e: Exception) { 1 }
        val cur = configuredCores(a)
        val labels = Array(max) { i ->
            val n = i + 1
            "$n 核" + when {
                n == 1 -> "（最省）"
                n == max -> "（全部核心）"
                else -> ""
            }
        }
        val selected = intArrayOf(cur)
        AlertDialog.Builder(a)
            .setTitle("本地模型 CPU 核心数")
            .setMessage("本地模型推理按这个核数并发；默认最多 6 核，保存后下一次运算生效。多源对齐的线程数在“每章对齐线程数”里单独设置。")
            .setSingleChoiceItems(labels, cur - 1) { _, which -> selected[0] = which + 1 }
            .setPositiveButton("保存") { _, _ ->
                try {
                    val c = a.store.conf()
                    c.put(CONF_CORES, selected[0])
                    a.store.saveConf(c)
                    a.toast("已保存：${selected[0]} 核")
                } catch (e: Exception) { a.toast("保存失败") }
                a.showSettings()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    @JvmStatic
    fun showTestDialog(a: MainActivity) {
        if (!available(a)) {
            AlertDialog.Builder(a)
                .setTitle("本地视觉模型")
                .setMessage("当前 APK 里没有内嵌模型或运行时文件。\n\n" + statusText(a) +
                    "\n\n请先重新构建并安装包含模型的版本。")
                .setPositiveButton("知道了", null)
                .show()
            return
        }
        AlertDialog.Builder(a)
            .setTitle("本地视觉模型（实验）")
            .setMessage(statusText(a) +
                "\n\n当前 CPU 核心数：${configuredCores(a)} 核，仅用于本地模型。模型推理单张约需 1～5 分钟，耗电/发热明显。它已接到离线缓存页的「本地大模型」和阅读器「去广告」按钮，用不同图源逐页比较广告/水印/清晰度，选出更干净、更清晰的版本并做画质增强；这里的按钮只单独测试内嵌模型。" +
                "\n\n使用内置样张运行一次识别。")
            .setPositiveButton("开始测试") { _, _ -> startTest(a) }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun startTest(a: MainActivity) {
        a.showPage(UiKit.indicator(a, "正在运行本地视觉模型…\n可能耗时几分钟，请保持 App 在前台"))
        Thread {
            var result: RunResult
            try {
                val image = copyAsset(a, TEST_ASSET)
                result = run(a, image, TEST_PROMPT, TEST_MAX_TOKENS, configuredCores(a))
            } catch (e: Exception) {
                Log.w(TAG, "test failed", e)
                result = RunResult(false, e.message ?: "运行失败", 0.0)
            }
            a.ui.post {
                if (a.isFinishing) return@post
                val msg = if (result.ok) {
                    "内置样张测试运行完成，耗时 " + String.format(java.util.Locale.US, "%.1f", result.seconds) +
                        " 秒。\n\n" + result.text.trim().take(4000)
                } else {
                    "运行失败，耗时 " + String.format(java.util.Locale.US, "%.1f", result.seconds) +
                        " 秒。\n\n" + result.text.trim().take(4000)
                }
                AlertDialog.Builder(a)
                    .setTitle(if (result.ok) "本地视觉测试完成" else "本地视觉测试失败")
                    .setMessage(msg)
                    .setCancelable(false)
                    .setPositiveButton("返回设置") { _, _ -> a.showSettings() }
                    .show()
            }
        }.start()
    }

    private fun copyAsset(a: Context, name: String): File {
        val out = File(a.cacheDir, name)
        a.assets.open(name).use { input ->
            FileOutputStream(out).use { output -> input.copyTo(output) }
        }
        return out
    }

    @JvmStatic
    fun run(a: Context, image: File, prompt: String, maxTokens: Int, threads: Int): RunResult {
        val rt = runtime(a)
        val m = model(a)
        val mm = mmproj(a)
        if (!rt.isFile || !m.isFile || !mm.isFile) {
            return RunResult(false, "缺少内嵌运行时或模型文件", 0.0)
        }
        val logFile = File(
            a.filesDir,
            "vision-llama-" + Thread.currentThread().id + "-" + System.currentTimeMillis() + ".log"
        )
        val cmd = ArrayList<String>()
        cmd.add(rt.absolutePath)
        cmd.add("-m"); cmd.add(m.absolutePath)
        cmd.add("--mmproj"); cmd.add(mm.absolutePath)
        cmd.add("-c"); cmd.add("2048")
        cmd.add("-n"); cmd.add(maxTokens.toString())
        cmd.add("-t"); cmd.add(threads.toString())
        cmd.add("--temp"); cmd.add("0.2")
        cmd.add("--top-p"); cmd.add("0.9")
        cmd.add("--image-max-tokens"); cmd.add(TEST_IMAGE_TOKENS.toString())
        // 使用模型自带的聊天模板（当前 1B 根目录 GGUF 模板已关闭思考），
        // 避免 llama.cpp 内置模板强制长推理导致答案被截断/误判。
        cmd.add("--jinja")
        cmd.add("--log-file"); cmd.add(logFile.absolutePath)
        cmd.add("--image"); cmd.add(image.absolutePath)
        cmd.add("-p"); cmd.add(prompt)
        val t0 = System.currentTimeMillis()
        var proc: Process? = null
        try {
            val pb = ProcessBuilder(cmd)
            pb.environment()["LD_LIBRARY_PATH"] = nativeDir(a).absolutePath
            val p = pb.start()
            proc = p
            val outBuf = StringBuilder()
            val errBuf = StringBuilder()
            val outThread = Thread {
                try {
                    p.inputStream.bufferedReader().use { r -> outBuf.append(r.readText()) }
                } catch (e: Exception) { }
            }
            val errThread = Thread {
                try {
                    p.errorStream.bufferedReader().use { r -> errBuf.append(r.readText()) }
                } catch (e: Exception) { }
            }
            outThread.isDaemon = true
            errThread.isDaemon = true
            outThread.start()
            errThread.start()
            val finished = AtomicBoolean(false)
            val timedOut = AtomicBoolean(false)
            val watchdog = Thread {
                try {
                    Thread.sleep(TEST_TIMEOUT_MS)
                    if (!finished.get()) {
                        timedOut.set(true)
                        try {
                            if (Build.VERSION.SDK_INT >= 26) p.destroyForcibly() else p.destroy()
                        } catch (e: Exception) { }
                    }
                } catch (e: InterruptedException) { }
            }
            watchdog.isDaemon = true
            watchdog.start()
            val code = p.waitFor()
            finished.set(true)
            watchdog.interrupt()
            outThread.join(3000)
            errThread.join(3000)
            val secs = (System.currentTimeMillis() - t0) / 1000.0
            val out = outBuf.toString().trim()
            val err = errBuf.toString().trim()
            if (timedOut.get()) {
                return RunResult(false, "推理超时（15 分钟）", secs)
            }
            return if (code == 0) {
                if (out.isNotEmpty()) RunResult(true, out, secs)
                else if (err.isNotEmpty()) RunResult(true, err, secs)
                else RunResult(true, "（模型没有输出）", secs)
            } else {
                Log.w(TAG, "llama exit $code; stderr tail: " + err.takeLast(1000))
                RunResult(false, "llama-mtmd-cli 退出码 $code\n" + err.takeLast(1200), secs)
            }
        } catch (e: Exception) {
            Log.w(TAG, "run failed", e)
            try { proc?.destroy() } catch (x: Exception) { }
            return RunResult(false, e.message ?: "启动失败", (System.currentTimeMillis() - t0) / 1000.0)
        }
    }
}
