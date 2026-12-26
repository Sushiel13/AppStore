package com.appbucket.laterbox

import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel

class MainActivity : FlutterActivity() {
    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, "laterbox/share").setMethodCallHandler { call, result ->
            when (call.method) {
                "inbox" -> result.success(Inbox.read(this))
                "inboxDone" -> {
                    Inbox.dropFirst(this, call.arguments as Int)
                    result.success(null)
                }
                else -> result.notImplemented()
            }
        }
    }
}
