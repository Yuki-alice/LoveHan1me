#![cfg_attr(all(windows, not(debug_assertions)), windows_subsystem = "windows")]

use std::{
    io::{self, BufRead, Read, Write},
    process::ExitCode,
    thread,
};

use tao::{
    dpi::LogicalSize,
    event::{Event, WindowEvent},
    event_loop::{ControlFlow, EventLoopBuilder},
    platform::run_return::EventLoopExtRunReturn,
    window::WindowBuilder,
};
use url::Url;
use wry::{NewWindowResponse, PermissionResponse, WebViewBuilder};

const MAX_URL_BYTES: usize = 8192;

fn https_page(raw: &str) -> Option<Url> {
    let url = Url::parse(raw).ok()?;
    (url.scheme() == "https"
        && url.host().is_some()
        && url.username().is_empty()
        && url.password().is_none())
    .then_some(url)
}

fn read_page() -> io::Result<Url> {
    let mut request = String::new();
    io::stdin()
        .lock()
        .take((MAX_URL_BYTES + 1) as u64)
        .read_line(&mut request)?;
    if request.len() <= MAX_URL_BYTES && request.ends_with('\n') {
        if let Some(page) = https_page(request.trim_end_matches(['\r', '\n'])) {
            return Ok(page);
        }
    }
    Err(io::Error::new(
        io::ErrorKind::InvalidInput,
        "Invalid verification address",
    ))
}

fn can_navigate(raw: &str) -> bool {
    matches!(raw, "about:blank" | "about:srcdoc") || https_page(raw).is_some()
}

fn page_title(page: &Url) -> String {
    format!("Cloudflare · {}", page.origin().ascii_serialization())
}

enum WindowMessage {
    Navigate(String),
    ParentClosed,
}

fn run() -> Result<(), Box<dyn std::error::Error>> {
    let page = read_page()?;
    let mut event_loop = EventLoopBuilder::<WindowMessage>::with_user_event().build();
    let window = WindowBuilder::new()
        .with_title(page_title(&page))
        .with_inner_size(LogicalSize::new(1000.0, 760.0))
        .with_min_inner_size(LogicalSize::new(420.0, 320.0))
        .with_visible(false)
        .build(&event_loop)?;

    let navigation = event_loop.create_proxy();
    let builder = WebViewBuilder::new()
        .with_incognito(true)
        // Some WebView backends use this callback for subframes as well as the main page.
        .with_navigation_handler(|target| can_navigate(&target))
        .with_new_window_req_handler(|_, _| NewWindowResponse::Deny)
        .with_permission_handler(|_| PermissionResponse::Deny)
        .with_on_page_load_handler(move |_, target| {
            let _ = navigation.send_event(WindowMessage::Navigate(target));
        });
    #[cfg(not(target_os = "linux"))]
    let webview = builder.build(&window)?;
    #[cfg(target_os = "linux")]
    let webview = {
        use tao::platform::unix::WindowExtUnix;
        use wry::WebViewBuilderExtUnix;

        let container = window
            .default_vbox()
            .ok_or_else(|| io::Error::other("GTK window container is missing"))?;
        builder.build_gtk(container)?
    };

    webview.load_url(page.as_str())?;
    window.set_visible(true);
    window.set_focus();
    {
        let mut stdout = io::stdout().lock();
        stdout.write_all(b"opened\n")?;
        stdout.flush()?;
    }

    let parent = event_loop.create_proxy();
    thread::spawn(move || {
        let _ = io::stdin().lock().fill_buf();
        let _ = parent.send_event(WindowMessage::ParentClosed);
    });

    event_loop.run_return(|event, _, flow| {
        *flow = ControlFlow::Wait;
        match event {
            Event::UserEvent(WindowMessage::ParentClosed)
            | Event::WindowEvent {
                event: WindowEvent::CloseRequested,
                ..
            } => *flow = ControlFlow::Exit,
            Event::UserEvent(WindowMessage::Navigate(target)) => {
                if let Some(current) = https_page(&target) {
                    window.set_title(&page_title(&current));
                }
            }
            _ => {}
        }
    });

    Ok(())
}

fn main() -> ExitCode {
    if run().is_ok() {
        ExitCode::SUCCESS
    } else {
        ExitCode::FAILURE
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn accepts_only_https_without_credentials() {
        assert!(https_page("https://example.com:8443/watch").is_some());
        assert!(https_page("http://example.com").is_none());
        assert!(https_page("file:///tmp/page").is_none());
        assert!(https_page("https://user@example.com").is_none());
    }

    #[test]
    fn permits_https_frames_and_rejects_local_or_external_protocols() {
        assert!(can_navigate("https://frame.example.com/check"));
        assert!(can_navigate("about:srcdoc"));
        assert!(!can_navigate("file:///tmp/page"));
        assert!(!can_navigate("javascript:alert(1)"));
        assert!(!can_navigate("custom-protocol://open"));
    }
}
