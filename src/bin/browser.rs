// Rust Maker Browser — aplikasi browser Windows (WebView2).
// Host ini membuka jendela WebView2 yang memuat browser.html — aplikasi
// browser ala Chrome (tab, URL bar, overlay omnibox, navigasi, unduhan).
// Halaman awal browser ini adalah ui.html, yaitu hasil program Rust-mu
// dari src/main.rs. File ini source code browser yang bisa kamu edit.
//
// Situs eksternal (mis. google.com) TIDAK dimuat sebagai iframe karena
// Google menolak di-embed (header X-Frame-Options / CSP frame-ancestors).
// Untuk itu shell mengirim URL lewat IPC, dan situsnya dimuat top-level
// ke WebView anak kedua yang posisinya tepat di bawah toolbar.

use std::{
    cell::{Cell, RefCell},
    path::PathBuf,
    rc::Rc,
};
use tao::{
    event::{Event, WindowEvent},
    event_loop::{ControlFlow, EventLoop},
    window::WindowBuilder,
};
use wry::{
    dpi::{LogicalPosition, LogicalSize},
    NewWindowResponse, Rect, WebView, WebViewBuilder,
};

const BROWSER_HTML: &str = include_str!("../../browser.html");

struct ExternalState {
    active: Cell<bool>,
    top: Cell<f64>,
    width: Cell<f64>,
    height: Cell<f64>,
    scale: Cell<f64>,
    url: RefCell<String>,
}

fn rect(x: f64, y: f64, w: f64, h: f64) -> Rect {
    Rect {
        position: LogicalPosition::new(x, y).into(),
        size: LogicalSize::new(w, h).into(),
    }
}

fn apply_layout(shell: &WebView, content: &WebView, state: &ExternalState) {
    let w = state.width.get().max(0.0);
    let h = state.height.get().max(0.0);
    let top = state.top.get().clamp(0.0, h);
    if state.active.get() {
        // Shell hanya selebar toolbar; konten top-level mengisi sisanya.
        let _ = shell.set_bounds(rect(0.0, 0.0, w, top));
        let _ = content.set_bounds(rect(0.0, top, w, (h - top).max(0.0)));
        let _ = content.set_visible(true);
    } else {
        let _ = shell.set_bounds(rect(0.0, 0.0, w, h));
        let _ = content.set_visible(false);
    }
}

fn download_path(suggested: &PathBuf) -> PathBuf {
    let mut name = suggested
        .file_name()
        .map(|s| s.to_string_lossy().into_owned())
        .filter(|s| !s.is_empty())
        .unwrap_or_else(|| "download".to_string());
    name = name
        .chars()
        .map(|c| if "\\/<>|:\"?*".contains(c) { '_' } else { c })
        .collect();
    let dir = std::env::var_os("USERPROFILE")
        .map(|h| PathBuf::from(h).join("Downloads"))
        .unwrap_or_else(|| std::env::current_dir().unwrap_or_else(|_| PathBuf::from(".")));
    let _ = std::fs::create_dir_all(&dir);
    let mut candidate = dir.join(&name);
    if candidate.exists() {
        let stem = PathBuf::from(&name)
            .file_stem()
            .map(|s| s.to_string_lossy().into_owned())
            .unwrap_or_else(|| name.clone());
        let ext = PathBuf::from(&name)
            .extension()
            .map(|s| s.to_string_lossy().into_owned())
            .unwrap_or_default();
        for i in 1..1000 {
            let n = if ext.is_empty() {
                format!("{} ({})", stem, i)
            } else {
                format!("{} ({}).{}", stem, i, ext)
            };
            candidate = dir.join(n);
            if !candidate.exists() {
                break;
            }
        }
    }
    candidate
}

fn main() -> wry::Result<()> {
    let event_loop = EventLoop::new();
    let window = WindowBuilder::new()
        .with_title("Rust Maker Browser")
        .with_inner_size(tao::dpi::LogicalSize::new(1280.0, 800.0))
        .build(&event_loop)
        .expect("Gagal membuat jendela browser");

    let logical = window.inner_size().to_logical::<f64>(window.scale_factor());
    let state = Rc::new(ExternalState {
        active: Cell::new(false),
        top: Cell::new(87.0),
        width: Cell::new(logical.width),
        height: Cell::new(logical.height),
        scale: Cell::new(window.scale_factor()),
        url: RefCell::new(String::new()),
    });

    // WebView konten: situs eksternal dimuat top-level di sini (bukan iframe),
    // jadi situs yang menolak embed seperti google.com tetap bisa terbuka.
    let shell_slot: Rc<RefCell<Option<Rc<WebView>>>> = Rc::new(RefCell::new(None));
    let shell_for_nav = shell_slot.clone();
    let shell_for_download = shell_slot.clone();
    let shell_for_download_shell = shell_slot.clone();
    let content_slot: Rc<RefCell<Option<Rc<WebView>>>> = Rc::new(RefCell::new(None));
    let content_for_new = content_slot.clone();
    let content = WebViewBuilder::new()
        .with_bounds(rect(0.0, 0.0, logical.width, logical.height))
        .with_new_window_req_handler(move |url, _features| {
            let c = content_for_new.borrow().clone();
            if let Some(c) = c {
                let _ = c.load_url(&url);
            }
            NewWindowResponse::Deny
        })
        .with_navigation_handler(move |url| {
            if url.starts_with("http://") || url.starts_with("https://") {
                let s = shell_for_nav.borrow().clone();
                if let Some(s) = s {
                    let _ = s.evaluate_script(&format!("window.__hostNav && window.__hostNav({:?});", url));
                }
            }
            true
        })
        .with_download_started_handler(|_url, path| {
            *path = download_path(path);
            true
        })
        .with_download_completed_handler(move |url, path, ok| {
            let s = shell_for_download.borrow().clone();
            if let Some(s) = s {
                let pstr = path.map(|p| p.to_string_lossy().into_owned()).unwrap_or_default();
                let _ = s.evaluate_script(&format!(
                    "window.__hostDownload && window.__hostDownload({:?},{:?},{});",
                    url, pstr, ok
                ));
            }
        })
        .build_as_child(&window)?;
    let content = Rc::new(content);
    *content_slot.borrow_mut() = Some(content.clone());
    let _ = content.set_visible(false);

    // WebView shell: browser.html (tab, toolbar, URL bar, unduhan).
    let shell_for_ipc = shell_slot.clone();
    let content_for_ipc = content.clone();
    let state_for_ipc = state.clone();
    let shell = WebViewBuilder::new()
        .with_html(BROWSER_HTML)
        .with_bounds(rect(0.0, 0.0, logical.width, logical.height))
        .with_ipc_handler(move |request| {
            let msg = request.body().as_str();
            if let Some(rest) = msg.strip_prefix("rust-maker-load:") {
                // Format: <url>|<top>|<width>|<height>
                let parts: Vec<&str> = rest.rsplitn(4, '|').collect();
                if parts.len() == 4 {
                    let top: f64 = parts[2].parse().unwrap_or(state_for_ipc.top.get());
                    let url = parts[3];
                    state_for_ipc.active.set(true);
                    state_for_ipc.top.set(top);
                    // Ukuran jendela otoritatif dari event Resized. Dimensi dari IPC
                    // sengaja diabaikan: shell sedang dikecilkan setinggi toolbar,
                    // sehingga innerHeight-nya bukan tinggi jendela sebenarnya.
                    *state_for_ipc.url.borrow_mut() = url.to_string();
                    let full_url = if url.starts_with("http://") || url.starts_with("https://") {
                        url.to_string()
                    } else {
                        format!("https://{}", url)
                    };
                    let _ = content_for_ipc.load_url(&full_url);
                    let shell_rc = shell_for_ipc.borrow().clone();
                    if let Some(s) = shell_rc {
                        apply_layout(&s, &content_for_ipc, &state_for_ipc);
                    }
                }
            } else if let Some(rest) = msg.strip_prefix("rust-maker-hide:") {
                // Format: <top>|<width>|<height>
                let parts: Vec<&str> = rest.rsplitn(3, '|').collect();
                if parts.len() == 3 {
                    state_for_ipc.top.set(parts[2].parse().unwrap_or(state_for_ipc.top.get()));
                }
                state_for_ipc.active.set(false);
                let shell_rc = shell_for_ipc.borrow().clone();
                if let Some(s) = shell_rc {
                    apply_layout(&s, &content_for_ipc, &state_for_ipc);
                }
            } else if msg == "rust-maker-back" {
                let _ = content_for_ipc.go_back();
            } else if msg == "rust-maker-forward" {
                let _ = content_for_ipc.go_forward();
            } else if msg == "rust-maker-reload" {
                if state_for_ipc.active.get() {
                    let _ = content_for_ipc.evaluate_script("location.reload();");
                }
            }
        })
        .with_download_started_handler(|_url, path| {
            *path = download_path(path);
            true
        })
        .with_download_completed_handler(move |url, path, ok| {
            let s = shell_for_download_shell.borrow().clone();
            if let Some(s) = s {
                let pstr = path.map(|p| p.to_string_lossy().into_owned()).unwrap_or_default();
                let _ = s.evaluate_script(&format!(
                    "window.__hostDownload && window.__hostDownload({:?},{:?},{});",
                    url, pstr, ok
                ));
            }
        })
        .build_as_child(&window)?;
    let shell = Rc::new(shell);
    *shell_slot.borrow_mut() = Some(shell.clone());

    let state_for_loop = state.clone();
    event_loop.run(move |event, _event_loop, control_flow| {
        *control_flow = ControlFlow::Wait;
        match event {
            Event::WindowEvent {
                event: WindowEvent::CloseRequested,
                ..
            } => {
                *control_flow = ControlFlow::Exit;
            }
            Event::WindowEvent {
                event: WindowEvent::Resized(size),
                ..
            } => {
                let scale = state_for_loop.scale.get().max(0.01);
                state_for_loop.width.set(size.width as f64 / scale);
                state_for_loop.height.set(size.height as f64 / scale);
                apply_layout(&shell, &content, &state_for_loop);
            }
            _ => {}
        }
    });
}
