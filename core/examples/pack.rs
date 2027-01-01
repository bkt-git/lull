//! Prints the filters as a file to publish: `LULL_FILTERS_VERSION=12 cargo run --example pack`
fn main() {
    println!("{}", serde_json::to_string(&lull_core::pack::Pack::built_in()).unwrap());
}
