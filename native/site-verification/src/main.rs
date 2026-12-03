#![cfg_attr(all(windows, not(debug_assertions)), windows_subsystem = "windows")]

use std::{
    io::{self, BufRead, Read, Write},
    process::ExitCode,
    thread,
    time::{Duration, Instant},
};

use tao::{
    dpi::LogicalSize,
    event::{Event, WindowEvent},
    event_loop::{ControlFlow, EventLoopBuilder},
    platform::run_return::EventLoopExtRunReturn,
    window::WindowBuilder,
};
use url::Url;
use wry::{NewWindowResponse, PermissionResponse, WebView, WebViewBuilder};

const MAX_URL_BYTES: usize = 8192;
const CHECK_INTERVAL: Duration = Duration::from_millis(750);
const PAGE_STATE: &str = r#"[
    location.href, document.title, navigator.userAgent, document.readyState,
    !!(window._cf_chl_opt || document.querySelector('#challenge-form, #challenge-stage')),
    document.contentType === 'text/html',
    performance.getEntriesByType('navigation')[0]?.responseStatus || 0
]"#;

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
    PageState(String),
    ParentClosed,
}

fn verified_page(snapshot: &str, site: &Url, current: &Url) -> Option<(String, u16)> {
    let (address, title, agent, state, challenged, html, status): (
        String,
        String,
        String,
        String,
        bool,
        bool,
        u16,
    ) = serde_json::from_str(snapshot).ok()?;
    let address = https_page(&address)?;
    let title = title.trim().to_lowercase();
    let challenge_title = [
        "just a moment",
        "请稍候",
        "attention required",
        "checking your browser",
    ]
    .iter()
    .any(|marker| title.contains(marker));
    (address.origin() == site.origin()
        && address == *current
        && state == "complete"
        && (!html || !title.is_empty())
        && !challenge_title
        && !challenged
        && (status == 0 || (200..300).contains(&status))
        && (1..=1024).contains(&agent.len())
        && agent.bytes().all(|byte| (b' '..=b'~').contains(&byte)))
    .then_some((agent, status))
}

fn read_clearance(webview: &WebView, site: &Url) -> Option<String> {
    let host = site.host_str()?;
    // WKWebView's cookies_for_url excludes parent-domain cookies. Use its native cookie store
    // so this also reads HttpOnly cookies, and check scope before crossing the process boundary.
    webview.cookies().ok()?.into_iter().find_map(|cookie| {
        let domain = cookie.domain()?.trim_matches('.');
        let valid_domain = host == domain
            || (domain.contains('.')
                && host
                    .strip_suffix(domain)
                    .is_some_and(|prefix| prefix.ends_with('.')));
        let value = cookie.value();
        (cookie.name() == "cf_clearance"
            && valid_domain
            && cookie.secure() == Some(true)
            && cookie.path() == Some("/")
            && (1..=4096).contains(&value.len())
            && value
                .bytes()
                .all(|byte| (b'!'..=b'~').contains(&byte) && !b"\";,\\".contains(&byte)))
        .then(|| value.to_owned())
    })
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

    let inspection = event_loop.create_proxy();
    let mut next_check = Instant::now() + CHECK_INTERVAL;
    let mut receipt = None;
    event_loop.run_return(|event, _, flow| {
        *flow = ControlFlow::WaitUntil(next_check);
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
            Event::UserEvent(WindowMessage::PageState(snapshot)) => {
                let current = webview.url().ok().and_then(|url| https_page(&url));
                if let Some((agent, status)) = current
                    .as_ref()
                    .and_then(|url| verified_page(&snapshot, &page, url))
                    && let Some(clearance) = read_clearance(&webview, &page)
                {
                    receipt = Some((clearance, agent, status));
                    *flow = ControlFlow::Exit;
                }
            }
            Event::NewEvents(_) if Instant::now() >= next_check => {
                next_check = Instant::now() + CHECK_INTERVAL;
                *flow = ControlFlow::WaitUntil(next_check);
                let proxy = inspection.clone();
                let _ = webview.evaluate_script_with_callback(PAGE_STATE, move |snapshot| {
                    let _ = proxy.send_event(WindowMessage::PageState(snapshot));
                });
            }
            _ => {}
        }
    });

    if let Some((clearance, agent, status)) = receipt {
        let mut stdout = io::stdout().lock();
        writeln!(stdout, "verified\n{clearance}\n{agent}\n{status}")?;
        stdout.flush()?;
    }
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

    #[test]
    fn requires_a_completed_same_origin_page_without_a_challenge() {
        let site = https_page("https://example.com/check").unwrap();
        let current = https_page("https://example.com/home").unwrap();
        let snapshot = |url: &str, title: &str, challenged, status| {
            serde_json::json!([
                url,
                title,
                "Browser/1.0",
                "complete",
                challenged,
                true,
                status
            ])
            .to_string()
        };
        assert_eq!(
            verified_page(
                &snapshot(current.as_str(), "Home", false, 200),
                &site,
                &current
            ),
            Some(("Browser/1.0".to_owned(), 200))
        );
        assert!(
            verified_page(
                &snapshot(current.as_str(), "Just a moment…", false, 200),
                &site,
                &current
            )
            .is_none()
        );
        assert!(
            verified_page(
                &snapshot(current.as_str(), "Home", true, 200),
                &site,
                &current
            )
            .is_none()
        );
        assert!(
            verified_page(
                &snapshot("https://other.example/home", "Home", false, 200),
                &site,
                &current
            )
            .is_none()
        );
        assert!(
            verified_page(
                &snapshot(current.as_str(), "Home", false, 403),
                &site,
                &current
            )
            .is_none()
        );
        assert!(
            verified_page(
                &snapshot(current.as_str(), "Home", false, 0),
                &site,
                &current
            )
            .is_some()
        );
    }
}
