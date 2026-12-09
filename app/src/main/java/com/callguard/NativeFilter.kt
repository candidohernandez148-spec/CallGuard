package com.callguard

/**
 * JNI bridge to the Rust allowlist matcher.
 * The native library is built by scripts/build-rust.sh before Android preBuild.
 */
internal class NativeFilter {
    external fun nativeShouldAllow(
        incomingNumber: String?,
        allowedNumbers: Array<String>
    ): Boolean

    companion object {
        init {
            System.loadLibrary("callguard_native")
        }
    }
}
