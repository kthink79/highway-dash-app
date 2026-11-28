package com.highwaydash.app

import android.app.Application

/**
 * 프로세스 시작점. 화면이 뜨기 전에 전역 크래시 기록기를 설치해,
 * 어느 스레드에서 터지든 다음 실행에서 원인을 확인할 수 있게 한다(v0.3.4).
 */
class HighwayDashApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashReporter.install(this)
    }
}
