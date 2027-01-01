//! Lets Kotlin talk to the engine.

use jni::objects::{JObject, JString};
use jni::sys::jstring;
use jni::JNIEnv;

#[no_mangle]
pub extern "system" fn Java_app_lull_android_Engine_call<'a>(mut env: JNIEnv<'a>, _: JObject<'a>, request: JString<'a>) -> jstring {
    let text: String = env.get_string(&request).map(Into::into).unwrap_or_default();
    env.new_string(lull_core::ffi::answer(&text)).map_or(std::ptr::null_mut(), |reply| reply.into_raw())
}
