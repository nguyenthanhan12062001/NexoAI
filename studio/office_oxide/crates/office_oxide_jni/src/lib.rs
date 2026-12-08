use jni::JNIEnv;
use jni::objects::{JClass, JString};
use jni::sys::{jboolean, jint, jstring, JNI_TRUE};
use office_oxide::create::create_from_markdown;
use office_oxide::edit::EditableDocument;
use office_oxide::xlsx::edit::CellValue;
use office_oxide::{Document, DocumentFormat};
use serde_json::json;

fn get_string(env: &mut JNIEnv<'_>, s: &JString<'_>) -> Result<String, String> {
    env.get_string(s)
        .map(|js| js.into())
        .map_err(|e| format!("JNI string error: {e}"))
}

fn json_ok(env: &mut JNIEnv<'_>, data: serde_json::Value) -> jstring {
    let payload = json!({
        "ok": true,
        "data": data
    })
    .to_string();
    env.new_string(payload)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

fn json_err(env: &mut JNIEnv<'_>, err: impl std::fmt::Display) -> jstring {
    let payload = json!({
        "ok": false,
        "error": err.to_string()
    })
    .to_string();
    env.new_string(payload)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

fn parse_format(ext: &str) -> Result<DocumentFormat, String> {
    match ext.trim().to_ascii_lowercase().as_str() {
        "docx" => Ok(DocumentFormat::Docx),
        "xlsx" => Ok(DocumentFormat::Xlsx),
        "pptx" => Ok(DocumentFormat::Pptx),
        other => Err(format!("Unsupported creation format: {other}")),
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_example_office_NativeOxideBridge_nativeIsAvailable(
    _env: JNIEnv<'_>,
    _class: JClass<'_>,
) -> jboolean {
    JNI_TRUE
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_example_office_NativeOxideBridge_nativeExtractText(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    path: JString<'_>,
) -> jstring {
    let path_str = match get_string(&mut env, &path) {
        Ok(s) => s,
        Err(e) => return json_err(&mut env, e),
    };
    match Document::open(&path_str) {
        Ok(doc) => json_ok(
            &mut env,
            json!({
                "format": doc.format().extension(),
                "text": doc.plain_text()
            }),
        ),
        Err(e) => json_err(&mut env, e),
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_example_office_NativeOxideBridge_nativeToMarkdown(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    path: JString<'_>,
) -> jstring {
    let path_str = match get_string(&mut env, &path) {
        Ok(s) => s,
        Err(e) => return json_err(&mut env, e),
    };
    match Document::open(&path_str) {
        Ok(doc) => json_ok(
            &mut env,
            json!({
                "format": doc.format().extension(),
                "markdown": doc.to_markdown()
            }),
        ),
        Err(e) => json_err(&mut env, e),
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_example_office_NativeOxideBridge_nativeToHtml(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    path: JString<'_>,
) -> jstring {
    let path_str = match get_string(&mut env, &path) {
        Ok(s) => s,
        Err(e) => return json_err(&mut env, e),
    };
    match Document::open(&path_str) {
        Ok(doc) => json_ok(
            &mut env,
            json!({
                "format": doc.format().extension(),
                "html": doc.to_html()
            }),
        ),
        Err(e) => json_err(&mut env, e),
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_example_office_NativeOxideBridge_nativeToIrJson(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    path: JString<'_>,
) -> jstring {
    let path_str = match get_string(&mut env, &path) {
        Ok(s) => s,
        Err(e) => return json_err(&mut env, e),
    };
    match Document::open(&path_str) {
        Ok(doc) => match doc.to_ir().to_json_string() {
            Ok(ir) => json_ok(
                &mut env,
                json!({
                    "format": doc.format().extension(),
                    "ir": ir
                }),
            ),
            Err(e) => json_err(&mut env, e),
        },
        Err(e) => json_err(&mut env, e),
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_example_office_NativeOxideBridge_nativeReplaceText(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    path: JString<'_>,
    find: JString<'_>,
    replace: JString<'_>,
) -> jstring {
    let path_str = match get_string(&mut env, &path) {
        Ok(s) => s,
        Err(e) => return json_err(&mut env, e),
    };
    let find_str = match get_string(&mut env, &find) {
        Ok(s) => s,
        Err(e) => return json_err(&mut env, e),
    };
    let replace_str = match get_string(&mut env, &replace) {
        Ok(s) => s,
        Err(e) => return json_err(&mut env, e),
    };
    let mut editable = match EditableDocument::open(&path_str) {
        Ok(doc) => doc,
        Err(e) => return json_err(&mut env, e),
    };
    let count = match editable.replace_text(&find_str, &replace_str) {
        Ok(n) => n,
        Err(e) => return json_err(&mut env, e),
    };
    match editable.save(&path_str) {
        Ok(()) => json_ok(&mut env, json!({ "replacements": count })),
        Err(e) => json_err(&mut env, e),
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_example_office_NativeOxideBridge_nativeSetXlsxCell(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    path: JString<'_>,
    sheet_index: jint,
    cell_ref: JString<'_>,
    value: JString<'_>,
    kind: JString<'_>,
) -> jstring {
    let path_str = match get_string(&mut env, &path) {
        Ok(s) => s,
        Err(e) => return json_err(&mut env, e),
    };
    let cell_str = match get_string(&mut env, &cell_ref) {
        Ok(s) => s,
        Err(e) => return json_err(&mut env, e),
    };
    let val_str = match get_string(&mut env, &value) {
        Ok(s) => s,
        Err(e) => return json_err(&mut env, e),
    };
    let kind_str = match get_string(&mut env, &kind) {
        Ok(s) => s,
        Err(e) => return json_err(&mut env, e),
    };
    let idx = if sheet_index < 0 { 0usize } else { sheet_index as usize };
    let cell_val = match kind_str.as_str() {
        "empty" => CellValue::Empty,
        "number" => match val_str.trim().parse::<f64>() {
            Ok(n) => CellValue::Number(n),
            Err(e) => return json_err(&mut env, format!("Invalid number '{val_str}': {e}")),
        },
        "bool" | "boolean" => match val_str.trim().to_ascii_lowercase().as_str() {
            "true" | "1" => CellValue::Boolean(true),
            "false" | "0" => CellValue::Boolean(false),
            _ => return json_err(&mut env, format!("Invalid boolean '{val_str}'")),
        },
        _ => CellValue::String(val_str),
    };
    let mut editable = match EditableDocument::open(&path_str) {
        Ok(doc) => doc,
        Err(e) => return json_err(&mut env, e),
    };
    if let Err(e) = editable.set_cell(idx, &cell_str, cell_val) {
        return json_err(&mut env, e);
    }
    match editable.save(&path_str) {
        Ok(()) => json_ok(&mut env, json!({ "updated": true })),
        Err(e) => json_err(&mut env, e),
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_example_office_NativeOxideBridge_nativeCreateFromMarkdown(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    markdown: JString<'_>,
    format: JString<'_>,
    out_path: JString<'_>,
) -> jstring {
    let md_str = match get_string(&mut env, &markdown) {
        Ok(s) => s,
        Err(e) => return json_err(&mut env, e),
    };
    let fmt_str = match get_string(&mut env, &format) {
        Ok(s) => s,
        Err(e) => return json_err(&mut env, e),
    };
    let path_str = match get_string(&mut env, &out_path) {
        Ok(s) => s,
        Err(e) => return json_err(&mut env, e),
    };
    let doc_format = match parse_format(&fmt_str) {
        Ok(f) => f,
        Err(e) => return json_err(&mut env, e),
    };
    match create_from_markdown(&md_str, doc_format, &path_str) {
        Ok(()) => json_ok(&mut env, json!({ "created": path_str })),
        Err(e) => json_err(&mut env, e),
    }
}
