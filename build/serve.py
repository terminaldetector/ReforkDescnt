"""Serve only the self-contained build on loopback. Python 3.8+."""
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
import webbrowser

HTML = Path(__file__).with_name("Vektor.html").read_bytes()
ADDRESS = ("127.0.0.1", 8765)

class GameHandler(BaseHTTPRequestHandler):
    def do_GET(self):
        if self.path not in ("/", "/Vektor.html"):
            self.send_error(404)
            return
        self.send_response(200)
        self.send_header("Content-Type", "text/html; charset=utf-8")
        self.send_header("Content-Length", str(len(HTML)))
        self.send_header("Cache-Control", "no-cache")
        self.end_headers()
        self.wfile.write(HTML)

if __name__ == "__main__":
    with ThreadingHTTPServer(ADDRESS, GameHandler) as server:
        url = "http://%s:%d/" % ADDRESS
        print("VEKTOR", url, "   Ctrl+C to stop", flush=True)
        webbrowser.open(url)
        try:
            server.serve_forever()
        except KeyboardInterrupt:
            pass
