"""Sentinel Mobile — Flet remote dashboard for nifty-sentinel-ai.

The Windows FastAPI bridge remains authoritative for engine state, risk checks,
and execution. This client only calls the explicitly configured bridge routes.
"""
from __future__ import annotations

import json
import re
from typing import Any
from urllib.parse import parse_qs, urlparse

import flet as ft
import requests


REQUEST_TIMEOUT = (5, 15)
DEFAULT_REFRESH_SECONDS = 10


def _control(name: str, fallback: str | None = None):
    """Resolve renamed Flet controls without tying the app to one release."""
    value = getattr(ft, name, None)
    if value is None and fallback:
        value = getattr(ft, fallback, None)
    if value is None:
        raise RuntimeError(f"Installed Flet does not provide {name}/{fallback or name}")
    return value


def _button(label: str, **kwargs):
    button_type = getattr(ft, "Button", None) or getattr(ft, "ElevatedButton", None)
    if button_type is None:
        raise RuntimeError("This Flet version provides neither Button nor ElevatedButton")
    return button_type(content=ft.Text(label), **kwargs)


def _extract_request_token(value: str) -> str:
    """Accept a raw request_token or a pasted callback URL."""
    value = (value or "").strip()
    if not value:
        raise ValueError("Paste the Zerodha callback URL or request_token.")
    if "://" in value:
        token = parse_qs(urlparse(value).query).get("request_token", [""])[0]
        if not token:
            raise ValueError("No request_token query parameter was found in that URL.")
        return token.strip()
    match = re.search(r"(?:^|[?&])request_token=([^&]+)", value)
    return (match.group(1).strip() if match else value)


def main(page: ft.Page) -> None:
    page.title = "Sentinel Mobile"
    page.theme_mode = getattr(getattr(ft, "ThemeMode", object), "DARK", "dark")
    page.padding = 12
    page.scroll = getattr(getattr(ft, "ScrollMode", object), "AUTO", "auto")

    # Session-only PIN: do not persist credentials in ordinary app preferences.
    state: dict[str, Any] = {
        "base_url": "",
        "pin": "",
        "connected": False,
        "status": {},
        "modules": {},
        "active_level": 1,
        "busy": False,
    }

    Text = ft.Text
    TextField = ft.TextField
    Column = ft.Column
    Row = ft.Row
    Container = ft.Container

    banner = Container(
        content=Text("DISCONNECTED · Configure the Tailscale bridge URL and app PIN."),
        padding=10,
        border_radius=8,
        bgcolor="#512020",
    )
    content = Column(expand=True, spacing=10, scroll=getattr(getattr(ft, "ScrollMode", object), "AUTO", "auto"))
    page.add(
        Text("SENTINEL MOBILE", size=22, weight=getattr(getattr(ft, "FontWeight", object), "BOLD", "bold")),
        banner,
        content,
    )

    base_url = TextField(label="Tailscale bridge base URL", hint_text="https://your-windows-host:8000", value="", expand=True)
    pin_field = TextField(label="App PIN (X-App-Pin)", password=True, can_reveal_password=True, expand=True)
    zerodha_url = TextField(
        label="Zerodha login URL",
        hint_text="Paste your Kite Connect login URL (with your configured api_key)",
        value="https://kite.zerodha.com/connect/login",
        expand=True,
    )
    callback_field = TextField(
        label="Zerodha callback URL or request_token",
        hint_text="Paste the redirect URL after login, or the request_token itself",
        expand=True,
    )
    lot_size = TextField(label="Lot Size", value="1", keyboard_type=getattr(getattr(ft, "KeyboardType", object), "NUMBER", "number"), width=150)
    daily_loss = TextField(label="Daily Max Loss", value="0", keyboard_type=getattr(getattr(ft, "KeyboardType", object), "NUMBER", "number"), width=180)
    mode_dropdown = ft.Dropdown(
        label="Trading Mode",
        value="PAPER",
        options=[
            ft.dropdown.Option("PAPER"),
            ft.dropdown.Option("LIVE"),
        ],
        width=180,
    )
    module_controls: dict[str, Any] = {}
    decisions_view = Text("No recent decisions loaded.", selectable=True)
    trades_view = Text("No recent trades loaded.", selectable=True)
    status_view = Text("Connect to load engine status.", selectable=True)

    def show_banner(message: str, kind: str = "info") -> None:
        colors = {
            "ok": "#174D32",
            "error": "#642525",
            "warning": "#66501B",
            "info": "#244466",
        }
        banner.bgcolor = colors.get(kind, colors["info"])
        banner.content = Text(message, color="#FFFFFF", selectable=True)
        page.update()

    def api_url(path: str) -> str:
        root = state["base_url"].strip().rstrip("/")
        if not root:
            raise ValueError("Enter the Tailscale bridge base URL first.")
        if not root.startswith(("http://", "https://")):
            raise ValueError("Bridge URL must start with http:// or https://.")
        # The bridge is expected to expose these routes at its configured root.
        return root + "/" + path.lstrip("/")

    def api_request(method: str, path: str, payload: dict | None = None) -> dict:
        if not state["pin"]:
            raise ValueError("Enter the app PIN before connecting.")
        headers = {"X-App-Pin": state["pin"], "Accept": "application/json"}
        if payload is not None:
            headers["Content-Type"] = "application/json"
        response = requests.request(
            method,
            api_url(path),
            headers=headers,
            json=payload,
            timeout=REQUEST_TIMEOUT,
        )
        try:
            body = response.json()
        except ValueError:
            body = {"detail": response.text[:500]}
        if not response.ok:
            detail = body.get("detail") or body.get("error") or response.reason
            raise RuntimeError(f"HTTP {response.status_code}: {detail}")
        if isinstance(body, dict) and body.get("ok") is False:
            error = body.get("error", {})
            raise RuntimeError(error.get("message", "Bridge rejected the request."))
        return body if isinstance(body, dict) else {"data": body}

    def unwrap(body: dict) -> dict:
        data = body.get("data", body)
        return data if isinstance(data, dict) else {"value": data}

    def pretty(value: Any) -> str:
        try:
            return json.dumps(value, indent=2, ensure_ascii=False, default=str)
        except (TypeError, ValueError):
            return str(value)

    def refresh_status(_=None) -> None:
        try:
            body = api_request("GET", "/status")
            data = unwrap(body)
            state["status"] = data
            state["connected"] = True
            state["modules"] = data.get("modules", state["modules"])
            status_view.value = pretty(data)
            render_modules()
            decisions_view.value = pretty(data.get("recent_decisions", []))
            trades_view.value = pretty(data.get("recent_trades", []))
            show_banner("CONNECTED · GET /status succeeded. Snapshot refreshed.", "ok")
            render_level(state["active_level"])
        except Exception as exc:
            state["connected"] = False
            show_banner(f"CONNECTION / API ERROR · {exc}", "error")

    def connect(_=None) -> None:
        state["base_url"] = base_url.value.strip()
        state["pin"] = pin_field.value or ""
        show_banner("CONNECTING · Checking the bridge with GET /status…", "info")
        refresh_status()

    def post_config(config: dict, success_message: str) -> None:
        try:
            api_request("POST", "/config", config)
            show_banner(success_message + " · Configuration request accepted; refreshing status.", "ok")
            refresh_status()
        except Exception as exc:
            show_banner(f"CONFIGURATION ERROR · {exc}", "error")

    def render_modules() -> None:
        module_controls.clear()
        controls = []
        modules = state.get("modules", {})
        if not isinstance(modules, dict) or not modules:
            controls.append(Text("No modules dictionary was returned by /status.", italic=True))
        else:
            for name, enabled in modules.items():
                switch = ft.Switch(
                    label=str(name),
                    value=bool(enabled),
                    on_change=lambda e, module=str(name): post_config(
                        {"modules": {module: bool(e.control.value)}},
                        f"Module '{module}' updated",
                    ),
                )
                module_controls[str(name)] = switch
                controls.append(switch)
        module_column.controls = controls
        if page:
            page.update()

    def save_risk_config(_=None) -> None:
        try:
            lots = int((lot_size.value or "").strip())
            max_loss = float((daily_loss.value or "").strip())
            if lots < 1:
                raise ValueError("Lot Size must be at least 1.")
            if max_loss < 0:
                raise ValueError("Daily Max Loss cannot be negative.")
            selected_mode = mode_dropdown.value or "PAPER"
            if selected_mode not in ("PAPER", "LIVE"):
                raise ValueError("Mode must be PAPER or LIVE.")
            post_config(
                {"mode": selected_mode, "lot_size": lots, "daily_max_loss": max_loss},
                "Risk settings submitted",
            )
        except Exception as exc:
            show_banner(f"INVALID CONFIGURATION · {exc}", "error")

    def send_control(action: str, confirmed: bool = False) -> None:
        if action == "KILL_SWITCH" and not confirmed:
            show_confirm(
                "Confirm KILL SWITCH",
                "This sends the KILL_SWITCH request to the Windows bridge. Confirm that you intend to activate the engine's configured kill-switch behavior.",
                lambda: send_control(action, True),
            )
            return
        if action in ("STOP", "KILL_SWITCH") and not confirmed:
            return
        try:
            api_request("POST", "/control", {"action": action})
            show_banner(
                f"{action} request accepted by the bridge. This is not proof of a completed engine transition; refreshing status.",
                "warning",
            )
            refresh_status()
        except Exception as exc:
            show_banner(f"{action} REQUEST FAILED · {exc}", "error")

    def submit_token(_=None) -> None:
        try:
            token = _extract_request_token(callback_field.value)
            api_request("POST", "/token", {"request_token": token})
            callback_field.value = ""
            show_banner("TOKEN SUBMITTED · Bridge accepted the request_token exchange.", "ok")
            refresh_status()
        except Exception as exc:
            show_banner(f"ZERODHA TOKEN ERROR · {exc}", "error")

    def show_confirm(title: str, message: str, on_yes) -> None:
        dialog = ft.AlertDialog(
            modal=True,
            title=Text(title),
            content=Text(message),
            actions=[
                _button("Cancel", on_click=lambda e: close_dialog()),
                _button("Confirm", on_click=lambda e: (close_dialog(), on_yes())),
            ],
        )

        def close_dialog():
            page.close(dialog) if hasattr(page, "close") else setattr(dialog, "open", False)
            page.update()

        page.open(dialog) if hasattr(page, "open") else setattr(dialog, "open", True)
        page.update()

    module_column = Column(spacing=4)

    def level_one():
        return [
            Text("L1 · CONNECTION & ENGINE CONTROL", size=18, weight="bold"),
            base_url,
            pin_field,
            Row([
                _button("Connect", on_click=connect),
                _button("Refresh GET /status", on_click=refresh_status),
            ], wrap=True),
            status_view,
            Text("ZERODHA AUTHENTICATION", size=16, weight="bold"),
            zerodha_url,
            _button("Open Zerodha login URL", on_click=lambda e: open_login()),
            callback_field,
            _button("Extract request_token and POST /token", on_click=submit_token),
            Text("ENGINE CONTROLS", size=16, weight="bold"),
            Row([
                _button("START", on_click=lambda e: show_confirm(
                    "Confirm START",
                    "Send a START request to the engine bridge?",
                    lambda: send_control("START", True),
                )),
                _button("STOP", on_click=lambda e: show_confirm(
                    "Confirm STOP",
                    "Send a STOP request to the engine bridge?",
                    lambda: send_control("STOP", True),
                )),
                _button("KILL SWITCH", on_click=lambda e: send_control("KILL_SWITCH")),
            ], wrap=True),
        ]

    def open_login():
        url = (zerodha_url.value or "").strip()
        if not url.startswith(("https://", "http://")):
            show_banner("Enter a valid Zerodha login URL.", "error")
            return
        try:
            page.launch_url(url)
        except Exception as exc:
            show_banner(f"Could not open login URL · {exc}", "error")

    def level_two():
        return [
            Text("L2 · MODULE SWITCHES", size=18, weight="bold"),
            Text("Switches are populated from the modules dictionary returned by GET /status. Each change posts only that module's new value to /config."),
            module_column,
        ]

    def level_three():
        return [
            Text("L3 · TRADING & RISK CONFIGURATION", size=18, weight="bold"),
            Text("LIVE mode is a consequential setting. The Windows engine must independently enforce its risk policy and authorization."),
            mode_dropdown,
            Row([lot_size, daily_loss], wrap=True),
            _button("Save via POST /config", on_click=save_risk_config),
        ]

    def level_four():
        return [
            Text("L4 · RECENT DECISIONS & TRADES", size=18, weight="bold"),
            Text("Recent data is shown as returned by GET /status; it is not treated as a live feed."),
            Text("RECENT DECISIONS", weight="bold"),
            decisions_view,
            Text("RECENT TRADES", weight="bold"),
            trades_view,
        ]

    renderers = {1: level_one, 2: level_two, 3: level_three, 4: level_four}

    def render_level(level: int) -> None:
        state["active_level"] = level
        content.controls = [
            Row(
                [
                    _button(f"L{i}", on_click=lambda e, selected=i: render_level(selected))
                    for i in range(1, 5)
                ],
                wrap=True,
            ),
            *renderers[level](),
        ]
        page.update()

    render_modules()
    render_level(1)


# Flet renamed its application entry point across releases. Prefer ft.run
# on current Flet; retain ft.app for older releases.
if __name__ == "__main__":
    runner = getattr(ft, "run", None) or getattr(ft, "app", None)
    if runner is None:
        raise RuntimeError("Installed Flet exposes neither ft.run nor ft.app.")
    runner(main)
