//! Lull's filter engine. Everything here is pure: no network, no storage, no clock.

pub mod ai;
pub mod bundle;
mod ffi;
pub mod link;
pub mod route;
pub mod settings;

pub use settings::{Settings, Site, Strictness};
