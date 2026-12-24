//! One function for Kotlin: run ferry's sync loop until the process ends.
//! Kotlin sets FERRY_HOME and FERRY_LOG with Os.setenv before it calls this.

use std::ffi::c_void;

/// `Native.run()` in Kotlin. Returns only when ferry cannot start
/// (no settings, no key, a folder missing); the reason is in the log.
#[no_mangle]
pub extern "C" fn Java_com_isene_ferry_Native_run(_env: *mut c_void, _class: *mut c_void) {
    if let Err(e) = ferry::client::run() {
        ferry::log(&format!("ferry stopped: {e}"));
    }
}
