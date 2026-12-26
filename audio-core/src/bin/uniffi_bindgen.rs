use camino::Utf8Path;
use uniffi_bindgen::bindings::KotlinBindingGenerator;
use uniffi_bindgen::library_mode::generate_bindings;
use uniffi_bindgen::EmptyCrateConfigSupplier;

fn main() {
    let args: Vec<String> = std::env::args().collect();
    if args.len() != 4 {
        eprintln!("Usage: {} <library_path> <config_path> <out_dir>", args[0]);
        std::process::exit(1);
    }

    let library = Utf8Path::new(&args[1]);
    let config = Utf8Path::new(&args[2]);
    let out_dir = Utf8Path::new(&args[3]);
    let supplier = EmptyCrateConfigSupplier;

    let components = generate_bindings(
        library,
        None,
        &KotlinBindingGenerator,
        &supplier,
        Some(config),
        out_dir,
        false,
    )
    .expect("Failed to generate Kotlin UniFFI bindings");

    if components.is_empty() {
        eprintln!(
            "ERROR: UniFFI found 0 components in '{}' (check that release symbols are not stripped).",
            library
        );
        std::process::exit(1);
    }
}
