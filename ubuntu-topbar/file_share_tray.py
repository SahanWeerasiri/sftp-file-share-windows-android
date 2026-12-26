#!/usr/bin/env python3
"""Ubuntu GNOME top bar StatusNotifierItem for WiFi File Share Server."""

import os
import signal
import subprocess
import sys
import threading
from gi.repository import Gio, GLib

PROJECT_DIR = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
STATUS_FILE = "/tmp/wifi-file-share-status.txt"
RECEIVED_DIR = os.path.join(PROJECT_DIR, "received-files")

SNI_XML = """
<node>
  <interface name="org.kde.StatusNotifierItem">
    <property name="Category" type="s" access="read"/>
    <property name="Id" type="s" access="read"/>
    <property name="Title" type="s" access="read"/>
    <property name="Status" type="s" access="read"/>
    <property name="IconName" type="s" access="read"/>
    <property name="Menu" type="o" access="read"/>
    <property name="ItemIsMenu" type="b" access="read"/>
    <method name="Activate">
      <arg type="i" name="x" direction="in"/>
      <arg type="i" name="y" direction="in"/>
    </method>
    <signal name="NewIcon"/>
    <signal name="NewStatus">
      <arg type="s" name="status"/>
    </signal>
  </interface>
</node>
"""

DBUSMENU_XML = """
<node>
  <interface name="com.canonical.dbusmenu">
    <property name="Version" type="u" access="read"/>
    <property name="Status" type="s" access="read"/>
    <method name="GetLayout">
      <arg type="i" name="parentId" direction="in"/>
      <arg type="i" name="recursionDepth" direction="in"/>
      <arg type="as" name="propertyNames" direction="in"/>
      <arg type="u" name="revision" direction="out"/>
      <arg type="(ia{sv}av)" name="layout" direction="out"/>
    </method>
    <method name="GetGroupProperties">
      <arg type="ai" name="ids" direction="in"/>
      <arg type="as" name="propertyNames" direction="in"/>
      <arg type="a(ia{sv})" name="properties" direction="out"/>
    </method>
    <method name="Event">
      <arg type="i" name="id" direction="in"/>
      <arg type="s" name="eventId" direction="in"/>
      <arg type="v" name="data" direction="in"/>
      <arg type="u" name="timestamp" direction="in"/>
    </method>
    <signal name="LayoutUpdated">
      <arg type="u" name="revision"/>
      <arg type="i" name="parent"/>
    </signal>
  </interface>
</node>
"""

ID_STATUS = 1
ID_TOGGLE = 2
ID_SEND_FILE = 3
ID_OPEN_FOLDER = 4
ID_OPEN_TERMINAL = 5
ID_QUIT = 6


class FileShareTray:
    def __init__(self, loop: GLib.MainLoop):
        self.loop = loop
        self.server_proc = None
        self.revision = 1
        self.status_info = {"STATE": "STOPPED", "SSID": "", "IP": "", "MOBILE": ""}

        self.bus = Gio.bus_get_sync(Gio.BusType.SESSION, None)
        self.bus_name = f"org.kde.StatusNotifierItem-{os.getpid()}-1"
        Gio.bus_own_name_on_connection(
            self.bus, self.bus_name, Gio.BusNameOwnerFlags.NONE, None, None
        )

        sni_info = Gio.DBusNodeInfo.new_for_xml(SNI_XML)
        menu_info = Gio.DBusNodeInfo.new_for_xml(DBUSMENU_XML)

        self.bus.register_object(
            "/StatusNotifierItem",
            sni_info.interfaces[0],
            self._on_sni_call,
            self._on_sni_prop,
            None,
        )
        self.bus.register_object(
            "/MenuBar",
            menu_info.interfaces[0],
            self._on_menu_call,
            self._on_menu_prop,
            None,
        )

        self._register_with_watcher()
        GLib.timeout_add_seconds(2, self._poll_status)

    def _register_with_watcher(self):
        try:
            self.bus.call_sync(
                "org.kde.StatusNotifierWatcher",
                "/StatusNotifierWatcher",
                "org.kde.StatusNotifierWatcher",
                "RegisterStatusNotifierItem",
                GLib.Variant("(s)", (self.bus_name,)),
                None,
                Gio.DBusCallFlags.NONE,
                -1,
                None,
            )
        except Exception as exc:
            print(f"Warning: could not register with StatusNotifierWatcher: {exc}", file=sys.stderr)

    def _is_running(self) -> bool:
        return self.server_proc is not None and self.server_proc.poll() is None

    def _read_status_file(self):
        info = {"STATE": "WAITING" if self._is_running() else "STOPPED", "SSID": "", "IP": "", "MOBILE": ""}
        if self._is_running() and os.path.exists(STATUS_FILE):
            try:
                with open(STATUS_FILE, "r", encoding="utf-8") as f:
                    for line in f:
                        if "=" in line:
                            k, v = line.strip().split("=", 1)
                            info[k] = v
            except OSError:
                pass
        return info

    def _poll_status(self) -> bool:
        new_info = self._read_status_file()
        if new_info != self.status_info:
            self.status_info = new_info
            self._notify_layout_changed()
        return True

    def _notify_layout_changed(self):
        self.revision += 1
        try:
            self.bus.emit_signal(
                None,
                "/MenuBar",
                "com.canonical.dbusmenu",
                "LayoutUpdated",
                GLib.Variant("(ui)", (self.revision, 0)),
            )
            self.bus.emit_signal(
                None,
                "/StatusNotifierItem",
                "org.kde.StatusNotifierItem",
                "NewIcon",
                None,
            )
        except Exception:
            pass

    def _icon_name(self) -> str:
        if not self._is_running():
            return "network-offline-symbolic"
        if self.status_info.get("STATE") == "CONNECTED":
            return "network-transmit-receive-symbolic"
        return "network-wireless-symbolic"

    def _status_label(self) -> str:
        if not self._is_running():
            return "Server: Stopped"
        state = self.status_info.get("STATE", "WAITING")
        ssid = self.status_info.get("SSID", "")
        ip = self.status_info.get("IP", "")
        mobile = self.status_info.get("MOBILE", "")
        if state == "CONNECTED" and mobile:
            return f"Connected: {mobile} ({ip})"
        if ssid:
            return f"Waiting on {ssid} ({ip})"
        return f"Waiting ({ip})" if ip else "Waiting for connection..."

    def _on_sni_prop(self, _conn, _sender, _path, _iface, prop_name):
        props = {
            "Category": GLib.Variant("s", "Communications"),
            "Id": GLib.Variant("s", "wifi-file-share"),
            "Title": GLib.Variant("s", "WiFi File Share"),
            "Status": GLib.Variant("s", "Active"),
            "IconName": GLib.Variant("s", self._icon_name()),
            "Menu": GLib.Variant("o", "/MenuBar"),
            "ItemIsMenu": GLib.Variant("b", True),
        }
        return props.get(prop_name)

    def _on_sni_call(self, _conn, _sender, _path, _iface, method, _params, invocation):
        if method == "Activate":
            if self._is_running():
                self.stop_server()
            else:
                self.start_server()
        invocation.return_value(None)

    def _on_menu_prop(self, _conn, _sender, _path, _iface, prop_name):
        if prop_name == "Version":
            return GLib.Variant("u", 3)
        if prop_name == "Status":
            return GLib.Variant("s", "normal")
        return None

    def _menu_item(self, item_id: int, label: str, enabled: bool = True) -> GLib.Variant:
        props = {
            "label": GLib.Variant("s", label),
            "enabled": GLib.Variant("b", enabled),
            "visible": GLib.Variant("b", True),
        }
        return GLib.Variant("(ia{sv}av)", (item_id, props, []))

    def _build_layout(self) -> GLib.Variant:
        running = self._is_running()
        connected = running and self.status_info.get("STATE") == "CONNECTED"
        children = [
            self._menu_item(ID_STATUS, self._status_label(), enabled=False),
            self._menu_item(ID_TOGGLE, "Stop Server" if running else "Start Server", enabled=True),
            self._menu_item(ID_SEND_FILE, "Send File to Mobile...", enabled=connected),
            self._menu_item(ID_OPEN_FOLDER, "Open Received Files", enabled=True),
            self._menu_item(ID_OPEN_TERMINAL, "Open Terminal Console", enabled=True),
            self._menu_item(ID_QUIT, "Quit", enabled=True),
        ]
        root_props = {"children-display": GLib.Variant("s", "submenu")}
        return GLib.Variant("(ia{sv}av)", (0, root_props, children))

    def _on_menu_call(self, _conn, _sender, _path, _iface, method, params, invocation):
        if method == "GetLayout":
            layout = self._build_layout()
            invocation.return_value(GLib.Variant.new_tuple(GLib.Variant("u", self.revision), layout))
        elif method == "GetGroupProperties":
            invocation.return_value(GLib.Variant("(a(ia{sv}))", ([],)))
        elif method == "Event":
            item_id, event_id, _data, _ts = params.unpack()
            if event_id == "clicked":
                self._handle_click(item_id)
            invocation.return_value(None)
        else:
            invocation.return_value(None)

    def _handle_click(self, item_id: int):
        if item_id == ID_TOGGLE:
            if self._is_running():
                self.stop_server()
            else:
                self.start_server()
        elif item_id == ID_SEND_FILE:
            threading.Thread(target=self._pick_and_send_file, daemon=True).start()
        elif item_id == ID_OPEN_FOLDER:
            os.makedirs(RECEIVED_DIR, exist_ok=True)
            subprocess.Popen(["xdg-open", RECEIVED_DIR])
        elif item_id == ID_OPEN_TERMINAL:
            self._open_terminal()
        elif item_id == ID_QUIT:
            self.stop_server()
            self.loop.quit()

    def start_server(self):
        if self._is_running():
            return
        os.makedirs(os.path.join(PROJECT_DIR, "bin"), exist_ok=True)
        os.makedirs(os.path.join(PROJECT_DIR, "lib"), exist_ok=True)
        os.makedirs(RECEIVED_DIR, exist_ok=True)

        subprocess.run(
            ["javac", "-d", "bin", "src/main/FileShareServer.java"],
            cwd=PROJECT_DIR,
            check=False,
        )
        self.server_proc = subprocess.Popen(
            ["java", "-cp", "bin:lib/*", "main.FileShareServer", "--gui"],
            cwd=PROJECT_DIR,
            stdin=subprocess.PIPE,
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
            text=True,
        )
        self.status_info = self._read_status_file()
        self._notify_layout_changed()
        subprocess.Popen(["notify-send", "-i", "network-wireless", "WiFi File Share", "Server started and waiting for Redmi 15."])

    def stop_server(self):
        if self._is_running():
            try:
                if self.server_proc.stdin:
                    self.server_proc.stdin.write("q\n")
                    self.server_proc.stdin.flush()
                self.server_proc.wait(timeout=3)
            except Exception:
                self.server_proc.terminate()
        self.server_proc = None
        if os.path.exists(STATUS_FILE):
            try:
                os.remove(STATUS_FILE)
            except OSError:
                pass
        self.status_info = {"STATE": "STOPPED", "SSID": "", "IP": "", "MOBILE": ""}
        self._notify_layout_changed()

    def _pick_and_send_file(self):
        if not self._is_running():
            return
        res = subprocess.run(
            ["zenity", "--file-selection", "--title=Select File to Send to Mobile"],
            capture_output=True,
            text=True,
        )
        if res.returncode == 0:
            path = res.stdout.strip()
            if path and self.server_proc and self.server_proc.stdin:
                try:
                    self.server_proc.stdin.write(f"send {path}\n")
                    self.server_proc.stdin.flush()
                except Exception:
                    pass

    def _open_terminal(self):
        cmd = f"cd '{PROJECT_DIR}' && ./run-server.sh"
        for term in (["ptyxis", "--", "bash", "-lc", cmd], ["gnome-terminal", "--", "bash", "-lc", cmd]):
            try:
                subprocess.Popen(term)
                return
            except FileNotFoundError:
                continue


def main():
    signal.signal(signal.SIGINT, signal.SIG_DFL)
    loop = GLib.MainLoop()
    FileShareTray(loop)
    loop.run()


if __name__ == "__main__":
    main()
