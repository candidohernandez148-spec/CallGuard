use jni::objects::{JObject, JObjectArray, JString};
use jni::sys::{jboolean, JNI_FALSE, JNI_TRUE};
use jni::JNIEnv;

fn phone_digits(value: &str) -> Option<String> {
    let mut digits = String::new();
    for (index, character) in value.trim().chars().enumerate() {
        if character.is_ascii_digit() {
            digits.push(character);
        } else if character == '+' && index == 0 {
            continue;
        } else if !matches!(character, ' ' | '-' | '(' | ')' | '.') {
            return None;
        }
    }
    if !(7..=15).contains(&digits.len()) {
        return None;
    }
    Some(digits)
}

fn is_allowed(incoming: Option<&str>, allowed: &[String]) -> bool {
    let Some(incoming) = incoming.and_then(phone_digits) else {
        return false;
    };

    allowed.iter().any(|entry| {
        phone_digits(entry).is_some_and(|normalized| normalized == incoming)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_callguard_NativeFilter_nativeShouldAllow(
    mut env: JNIEnv,
    _receiver: JObject,
    incoming_number: JString,
    allowed_numbers: JObjectArray,
) -> jboolean {
    let incoming = if incoming_number.is_null() {
        None
    } else {
        match env.get_string(&incoming_number) {
            Ok(value) => Some(value.to_string_lossy().into_owned()),
            Err(_) => None,
        }
    };

    let mut allowed = Vec::new();
    let length = match env.get_array_length(&allowed_numbers) {
        Ok(length) => length,
        Err(_) => return JNI_FALSE,
    };

    for index in 0..length {
        let item = match env.get_object_array_element(&allowed_numbers, index) {
            Ok(item) if !item.is_null() => item,
            _ => continue,
        };
        let value = JString::from(item);
        let text = env
            .get_string(&value)
            .ok()
            .map(|s| s.to_string_lossy().into_owned());
        // Free the local reference now: ART aborts the whole process once a single native
        // call holds ~512 live local references, which a long allowlist would reach.
        let _ = env.delete_local_ref(value);
        if let Some(text) = text {
            allowed.push(text);
        }
    }

    if is_allowed(incoming.as_deref(), &allowed) {
        JNI_TRUE
    } else {
        JNI_FALSE
    }
}

#[cfg(test)]
mod tests {
    use super::{is_allowed, phone_digits};

    #[test]
    fn matches_numbers_after_removing_phone_formatting() {
        assert!(is_allowed(
            Some("+52 (998) 123-4567"),
            &["+52 998 123 4567".to_string()]
        ));
    }

    #[test]
    fn rejects_unlisted_and_unavailable_numbers() {
        let allowlist = vec!["5551234567".to_string()];
        assert!(!is_allowed(Some("5557654321"), &allowlist));
        assert!(!is_allowed(None, &allowlist));
        assert!(!is_allowed(Some("private"), &allowlist));
    }

    #[test]
    fn rejects_alphabetic_or_unexpected_characters() {
        let allowlist = vec!["private 1234567".to_string()];
        assert!(!is_allowed(Some("unknown-1234567"), &allowlist));
        assert!(!is_allowed(Some("1234567;123"), &allowlist));
    }

    #[test]
    fn rejects_misplaced_plus_and_excess_digits() {
        assert_eq!(phone_digits("++529981234567"), None);
        assert_eq!(phone_digits("52+9981234567"), None);
        assert_eq!(phone_digits("1234567890123456"), None);
    }

    #[test]
    fn rejects_too_short_digit_sequences() {
        assert!(!is_allowed(Some("123456"), &["123456".to_string()]));
    }

    #[test]
    fn large_allowlist_stress_keeps_exact_matching() {
        let mut allowlist: Vec<String> = (0..10_000)
            .map(|index| format!("+1 202 555 {:04}", index % 10_000))
            .collect();
        allowlist.push("+52 (998) 123-4567".to_string());

        assert!(is_allowed(Some("+52 998 123 4567"), &allowlist));
        assert!(!is_allowed(Some("+52 999 123 4567"), &allowlist));
        assert!(!is_allowed(Some("unknown-1234567"), &allowlist));
    }

    #[test]
    fn normalization_keeps_only_supported_phone_formatting() {
        assert_eq!(phone_digits("+52 (998)-123.4567").as_deref(), Some("529981234567"));
        assert_eq!(phone_digits("private-1234567"), None);
    }
}
