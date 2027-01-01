//! Lull's filter engine. Everything here is pure: no network, no storage, no clock.

pub mod ai;
pub mod bundle;
pub mod ffi;
pub mod link;
pub mod pack;
pub mod route;
pub mod settings;
pub mod sponsor;

pub use settings::{Settings, Site, Strictness};
