package com.callguard

/**
 * JNI bridge to the Rust number matcher and call classification.
 * The native library is built by scripts/build-rust.sh before Android preBuild.
 */
internal class NativeFilter {
    external fun nativeShouldAllow(
        incomingNumber: String?,
        allowedNumbers: Array<String>
    ): Boolean

    external fun nativeClassify(outcome: Int): Int

    external fun nativeAlert(enabled: Boolean, privateMode: Boolean, hidden: Boolean,
                             hasName: Boolean, hasNumber: Boolean): Int

    companion object {
        init {
            System.loadLibrary("callguard_native")
        }
    }
}
