// Stable JNI values shared with CallClassification.kt, independent of enum order.
use jni::objects::JObject;
use jni::sys::{jboolean, jint};
use jni::JNIEnv;

const INCOMING: jint = 1;
const OUTGOING: jint = 2;
const BLOCKED: jint = 3;
const SILENCED: jint = 4;

fn classify(outcome: jint) -> jint {
    match outcome {
        1 | 5 => INCOMING, // detected or legacy allowed
        2 | 6 => OUTGOING, // detected or legacy placed
        3 => BLOCKED,
        4 => SILENCED,
        _ => 0,
    }
}

#[no_mangle]
pub extern "system" fn Java_com_callguard_NativeFilter_nativeClassify(
    _env: JNIEnv,
    _receiver: JObject,
    outcome: jint,
) -> jint {
    classify(outcome)
}

fn alert(enabled: bool, private: bool, hidden: bool, name: bool, number: bool) -> jint {
    match (enabled, private, hidden, name, number) {
        (false, ..) | (_, true, ..) => 0, // suppress
        (_, _, true, ..) => 1,            // generic
        (_, _, _, true, _) => 2,          // saved contact
        (_, _, _, _, true) => 3,          // phone number
        _ => 4,                           // withheld
    }
}

// Identity data stays on the Android side. Only availability flags cross JNI.
#[no_mangle]
pub extern "system" fn Java_com_callguard_NativeFilter_nativeAlert(
    _env: JNIEnv,
    _receiver: JObject,
    enabled: jboolean,
    private: jboolean,
    hidden: jboolean,
    name: jboolean,
    number: jboolean,
) -> jint {
    alert(
        enabled != 0,
        private != 0,
        hidden != 0,
        name != 0,
        number != 0,
    )
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn legacy_outcomes_share_their_current_category() {
        assert_eq!(
            [0, 1, 2, 3, 4, 5, 6, 7].map(classify),
            [0, 1, 2, 3, 4, 1, 2, 0]
        );
    }

    #[test]
    fn privacy_precedes_contact_and_number() {
        for i in 0..32 {
            let result = alert(i & 1 != 0, i & 2 != 0, i & 4 != 0, i & 8 != 0, i & 16 != 0);
            if i & 3 != 1 {
                assert_eq!(result, 0);
            } else if i & 4 != 0 {
                assert_eq!(result, 1);
            } else {
                assert_eq!(result, [4, 2, 3, 2][i >> 3]);
            }
        }
    }
}
