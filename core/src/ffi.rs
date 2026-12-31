//! The C door into the engine: one JSON request in, one JSON reply out.

use crate::{ai, bundle, link, route, Settings, Site};
use serde::Deserialize;
use serde_json::{json, Value};
use std::ffi::{c_char, CStr, CString};
use std::panic::catch_unwind;

#[derive(Deserialize)]
#[serde(tag = "op", rename_all = "lowercase")]
enum Request {
    Bundle { site: Site, settings: Settings },
    Decide { url: String, previous: Option<String>, settings: Settings },
    Link { text: String },
    Score { texts: Vec<String>, settings: Settings },
}

fn handle(request: &str) -> Result<Value, String> {
    let request: Request = serde_json::from_str(request).map_err(|e| e.to_string())?;
    match request {
        Request::Bundle { site, settings } => serde_json::to_value(bundle::build(site, &settings)),
        Request::Decide { url, previous, settings } => {
            serde_json::to_value(route::decide(&url, previous.as_deref(), &settings))
        }
        Request::Link { text } => serde_json::to_value(link::find(&text)),
        Request::Score { texts, settings } => serde_json::to_value(
            texts.iter().map(|t| settings.hide_ai && ai::should_hide(t, settings.ai_strictness)).collect::<Vec<_>>(),
        ),
    }
    .map_err(|e| e.to_string())
}

/// # Safety
/// `request` must be NULL or a NUL-terminated string that stays valid during the call.
#[no_mangle]
pub unsafe extern "C" fn lull_call(request: *const c_char) -> *mut c_char {
    let reply = catch_unwind(|| {
        if request.is_null() {
            return Err("no request".to_owned());
        }
        let text = unsafe { CStr::from_ptr(request) }.to_str().map_err(|e| e.to_string())?;
        handle(text)
    })
    .unwrap_or_else(|_| Err("the engine crashed".to_owned()));
    let json = match reply {
        Ok(Value::Null) => json!({ "error": "nothing found" }),
        Ok(value) => json!({ "ok": value }),
        Err(message) => json!({ "error": message }),
    };
    // serde_json escapes NUL, so this cannot fail.
    CString::new(json.to_string()).unwrap_or_default().into_raw()
}

/// # Safety
/// `reply` must come from `lull_call` and be freed once.
#[no_mangle]
pub unsafe extern "C" fn lull_free(reply: *mut c_char) {
    if !reply.is_null() {
        drop(unsafe { CString::from_raw(reply) });
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn call(request: &str) -> Value {
        let c = CString::new(request).unwrap();
        unsafe {
            let p = lull_call(c.as_ptr());
            let v = serde_json::from_str(CStr::from_ptr(p).to_str().unwrap()).unwrap();
            lull_free(p);
            v
        }
    }

    #[test]
    fn round_trips() {
        let v = call(r#"{"op":"decide","url":"https://m.youtube.com/shorts/a","settings":{}}"#);
        assert_eq!(v, json!({"ok":{"action":"redirect","url":"https://m.youtube.com/watch?v=a"}}));
        let v = call(r#"{"op":"decide","url":"https://m.youtube.com/","settings":{}}"#);
        assert_eq!(v, json!({"ok":{"action":"allow"}}));
        let v = call(r##"{"op":"score","texts":["hi","#aiart"],"settings":{"aiStrictness":"balanced"}}"##);
        assert_eq!(v, json!({"ok":[false,true]}));
    }

    #[test]
    fn bad_input_is_an_error_not_a_crash() {
        assert!(call("nope")["error"].is_string());
        let v = unsafe { CStr::from_ptr(lull_call(std::ptr::null())) };
        assert!(v.to_str().unwrap().contains("error"));
    }
}
