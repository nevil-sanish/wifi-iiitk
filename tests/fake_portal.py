"""A stand-in for the college login page. Usage: fake_portal.py CERT KEY STATE_DIR

Prints "HTTP_PORT HTTPS_PORT". STATE_DIR/online exists while "signed in"; STATE_DIR/mode picks the
kind of page; STATE_DIR/posts records whether a password reached each port.
"""
import http.server, pathlib, ssl, sys, threading, urllib.parse

cert, key, state = sys.argv[1], sys.argv[2], pathlib.Path(sys.argv[3])
USER, PASSWORD, MAGIC = "student", " p&ss=w%rd +\u00e9'\"$x", "0a1b2c3d4e5f6071"
ports = {}


class Portal(http.server.BaseHTTPRequestHandler):
    def reply(self, code, body=""):
        data = body.encode()
        self.send_response(code)
        self.send_header("Content-Length", str(len(data)))
        self.send_header("Connection", "close")
        self.end_headers()
        self.wfile.write(data)

    def go(self, url):
        self.reply(200, f'<html><script>window.location="{url}";</script></html>')

    def do_GET(self):
        mode = (state / "mode").read_text().strip()
        secure = f"https://127.0.0.1:{ports['https']}"
        plain = f"http://127.0.0.1:{ports['http']}"
        path = self.path.split("?")[0]
        if path == "/generate_204":
            if (state / "online").exists():
                return self.reply(204)
            if mode == "other":
                return self.reply(200, "Welcome to Cafe Wi-Fi")
            return self.go({"http": f"{plain}/form/fgtauth", "stranger": f"https://localhost:{ports['https']}/fgtauth"}
                           .get(mode, f"{plain}/hop/fgtauth") + f"?{MAGIC}")
        if path == "/hop/fgtauth":
            return self.go(f"{secure}/fgtauth?{MAGIC}")
        if path == "/keepalive":
            (state / "kept").touch()
            return self.reply(200, "keepalive")
        self.reply(200, f'<form action="/" method="post"><input type="hidden" name="magic" value="{MAGIC}"></form>')

    def do_POST(self):
        body = self.rfile.read(int(self.headers["Content-Length"])).decode()
        fields = dict(urllib.parse.parse_qsl(body, keep_blank_values=True))
        port = "https" if self.server.server_port == ports["https"] else "http"
        with (state / "posts").open("a") as posts:
            posts.write(port + "\n")
        if (fields.get("username"), fields.get("password"), fields.get("magic")) == (USER, PASSWORD, MAGIC):
            (state / "online").touch()
            return self.go(f"https://127.0.0.1:{ports['https']}/keepalive?0f0e0d0c")
        # Only ever the made-up test login, so it is safe to show.
        (state / "wrong").write_text(ascii(fields))
        self.reply(200, "Firewall authentication failed. Please try again.")

    def log_message(self, *_):
        pass


plain = http.server.ThreadingHTTPServer(("127.0.0.1", 0), Portal)
secure = http.server.ThreadingHTTPServer(("127.0.0.1", 0), Portal)
context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
context.load_cert_chain(cert, key)
secure.socket = context.wrap_socket(secure.socket, server_side=True, do_handshake_on_connect=False)
ports.update(http=plain.server_port, https=secure.server_port)
threading.Thread(target=secure.serve_forever, daemon=True).start()
print(ports["http"], ports["https"], flush=True)
plain.serve_forever()
