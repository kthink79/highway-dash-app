package com.highwaydash.app

import android.content.Context
import android.util.Log
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 마지막 미처리 예외를 기기에 남겨 두고, 다음 실행 때 화면에 알려 준다(v0.3.4).
 *
 * "출발" 을 누르면 아무 설명 없이 앱이 종료된다는 제보가 이어져, 원인을 알 수 없는
 * 종료라도 최소한 무슨 예외가 어느 스레드에서 났는지는 사용자가 볼 수 있게 한다.
 *
 * - [install] 은 프로세스당 한 번만 등록한다(Application.onCreate).
 * - 크래시 시 스레드명·예외 클래스·메시지·스택 상단 [STACK_LINES] 줄을 SharedPreferences 에
 *   `commit()` 으로 즉시 기록한다(프로세스가 곧바로 죽으므로 apply 로는 유실될 수 있다).
 *   기록 뒤에는 기존 핸들러로 넘겨 시스템의 기본 크래시 처리(프로세스 종료)는 그대로 둔다.
 * - 기록이 없으면 [pending] 은 null 이므로 정상 실행에서는 아무것도 보이지 않는다.
 */
object CrashReporter {

    private const val TAG = "CrashReporter"
    private const val PREFS = "highway_dash_crash"
    private const val KEY_THREAD = "last_thread"
    private const val KEY_CLASS = "last_exception_class"
    private const val KEY_MESSAGE = "last_message"
    private const val KEY_STACK = "last_stack"
    private const val KEY_AT = "last_at"
    private const val KEY_VERSION = "last_version"

    /** 저장하는 스택트레이스 줄 수. */
    private const val STACK_LINES = 15

    @Volatile
    private var installed = false

    /** 앱 시작 시 한 번 호출한다. 여러 번 불러도 중복 등록되지 않는다. */
    fun install(context: Context) {
        if (installed) return
        installed = true
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            // 기록 저장이 실패해도 원래의 크래시 처리는 반드시 이어 간다.
            try {
                save(app, thread, error)
            } catch (t: Throwable) {
                Log.e(TAG, "크래시 기록 실패", t)
            }
            if (previous != null) {
                previous.uncaughtException(thread, error)
            }
        }
    }

    /** 지난 실행의 크래시 기록. 없으면 null. */
    fun pending(context: Context): CrashInfo? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val exceptionClass = prefs.getString(KEY_CLASS, null) ?: return null
        return CrashInfo(
            at = prefs.getString(KEY_AT, "").orEmpty(),
            version = prefs.getString(KEY_VERSION, "").orEmpty(),
            thread = prefs.getString(KEY_THREAD, "").orEmpty(),
            exceptionClass = exceptionClass,
            message = prefs.getString(KEY_MESSAGE, "").orEmpty(),
            stack = prefs.getString(KEY_STACK, "").orEmpty(),
        )
    }

    /** 사용자가 확인했으니 기록을 지운다(다음 실행에서 다시 뜨지 않는다). */
    fun clear(context: Context) {
        runCatching {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .clear()
                .commit()
        }
    }

    private fun save(context: Context, thread: Thread, error: Throwable) {
        val writer = StringWriter()
        PrintWriter(writer).use { error.printStackTrace(it) }
        val stack = writer.toString()
            .lineSequence()
            .take(STACK_LINES)
            .joinToString("\n")
        val at = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.KOREA).format(Date())
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_THREAD, thread.name)
            .putString(KEY_CLASS, error.javaClass.name)
            .putString(KEY_MESSAGE, error.message ?: "")
            .putString(KEY_STACK, stack)
            .putString(KEY_AT, at)
            .putString(KEY_VERSION, versionName(context))
            .commit()
    }

    @Suppress("DEPRECATION")
    private fun versionName(context: Context): String =
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
        }.getOrDefault("")
}

/** 저장된 크래시 요약. [summary] 는 "복사" 버튼이 클립보드로 넘기는 문자열이다. */
data class CrashInfo(
    val at: String,
    val version: String,
    val thread: String,
    val exceptionClass: String,
    val message: String,
    val stack: String,
) {
    fun summary(): String = buildString {
        appendLine("하이웨이 대시 비정상 종료 기록")
        appendLine("시각: $at")
        appendLine("버전: $version")
        appendLine("스레드: $thread")
        appendLine("예외: $exceptionClass")
        if (message.isNotBlank()) appendLine("메시지: $message")
        append(stack)
    }.trimEnd()

    /** 첫 줄에 보여 줄 짧은 원인. */
    fun headline(): String = if (message.isBlank()) exceptionClass else "$exceptionClass: $message"
}
