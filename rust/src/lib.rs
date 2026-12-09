use jni::objects::{JObject, JObjectArray, JString};
use jni::sys::{jboolean, JNI_FALSE, JNI_TRUE};
use jni::JNIEnv;

fn digits_only(value: &str) -> String {
    value.chars().filter(char::is_ascii_digit).collect()
}

fn is_allowed(incoming: Option<&str>, allowed: &[String]) -> bool {
    let Some(incoming) = incoming else {
        return false;
    };

    let candidate = digits_only(incoming);
    if candidate.is_empty() {
        return false;
    }

    allowed.iter().any(|entry| {
        let normalized = digits_only(entry);
        !normalized.is_empty() && normalized == candidate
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
        if let Ok(value) = env.get_string(&value) {
            allowed.push(value.to_string_lossy().into_owned());
        };
    }

    if is_allowed(incoming.as_deref(), &allowed) {
        JNI_TRUE
    } else {
        JNI_FALSE
    }
}

#[cfg(test)]
mod tests {
    use super::{digits_only, is_allowed};

    #[test]
    fn matches_numbers_after_removing_formatting() {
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
    fn normalization_keeps_only_digits() {
        assert_eq!(digits_only("+52 (998)-123"), "52998123");
    }
}
