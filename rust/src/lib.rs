mod identity;

use jni::objects::{JObject, JObjectArray, JString};
use jni::sys::{jboolean, JNI_FALSE, JNI_TRUE};
use jni::JNIEnv;

// Fixed-size E.164 digits avoid heap allocation while scanning legacy lists.
fn phone_digits(value: &str) -> Option<[u8; 15]> {
    let mut digits = [0; 15];
    let mut len = 0;
    for (index, character) in value.trim().chars().enumerate() {
        if character.is_ascii_digit() {
            *digits.get_mut(len)? = character as u8;
            len += 1;
        } else if character == '+' && index == 0 {
            continue;
        } else if !matches!(character, ' ' | '-' | '(' | ')' | '.') {
            return None;
        }
    }
    if !(7..=15).contains(&len) {
        return None;
    }
    Some(digits)
}

#[cfg(test)]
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

    let Some(target) = incoming.as_deref().and_then(phone_digits) else {
        return JNI_FALSE;
    };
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
        let matched = env.get_string(&value).ok()
            .and_then(|s| phone_digits(&s.to_string_lossy()))
            .is_some_and(|digits| digits == target);
        let _ = env.delete_local_ref(value);
        if matched {
            return JNI_TRUE;
        }
    }
    JNI_FALSE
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
    fn distinguishes_trailing_zero_from_padding() {
        assert_ne!(phone_digits("1234567"), phone_digits("12345670"));
        assert_eq!(phone_digits("+123456789012345"), Some(*b"123456789012345"));
    }

    #[test]
    fn normalization_keeps_only_supported_phone_formatting() {
        assert_eq!(phone_digits("+52 (998)-123.4567"), Some(*b"529981234567\0\0\0"));
        assert_eq!(phone_digits("private-1234567"), None);
    }
}
