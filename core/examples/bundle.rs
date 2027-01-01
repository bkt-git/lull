//! Prints the bundle for a site, for the browser tests: `cargo run --example bundle -- youtube '{}'`
fn main() {
    let mut args = std::env::args().skip(1);
    let site = serde_json::from_value(args.next().expect("site").into()).expect("instagram or youtube");
    let settings = serde_json::from_str(&args.next().unwrap_or_else(|| "{}".into())).expect("settings");
    println!("{}", serde_json::to_string(&lull_core::bundle::build(site, &settings, &lull_core::pack::Pack::built_in())).unwrap());
}
