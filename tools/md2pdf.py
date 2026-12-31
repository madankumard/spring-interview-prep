"""Convert the notes Markdown files to PDF: Markdown -> styled HTML -> headless Chrome print.

Needs Python 3, Google Chrome, and: pip install markdown-it-py pygments

Usage (from the repo root):
    python tools/md2pdf.py                      # every notes/*.md -> notes/pdf/<name>.pdf (dark)
    python tools/md2pdf.py notes/aop.md         # one file
    python tools/md2pdf.py --theme light        # light theme -> notes/pdf/<name>-light.pdf
"""
import argparse
import html
import subprocess
import sys
import tempfile
from pathlib import Path

from markdown_it import MarkdownIt
from pygments import highlight
from pygments.formatters import HtmlFormatter
from pygments.lexers import get_lexer_by_name
from pygments.util import ClassNotFound

CHROME = r"C:\Program Files\Google\Chrome\Application\chrome.exe"


def highlight_code(code, lang, _attrs):
    try:
        lexer = get_lexer_by_name(lang or "text")
    except ClassNotFound:
        lexer = get_lexer_by_name("text")
    return highlight(code, lexer, HtmlFormatter(nowrap=True))


CSS = """
@page { size: A4; margin: 0; }
/* page margins as content: thead/tfoot spacers repeat on every printed page, side padding on the cell */
table.page { width: 100%; border-collapse: collapse; }
table.page > thead td { height: 15mm; padding: 0; border: 0; }
table.page > tfoot td { height: 16mm; padding: 0; border: 0; }
table.page > tbody > tr > td { padding: 0 15mm; border: 0; }
* { box-sizing: border-box; }
body { font-family: "Segoe UI", Arial, sans-serif; font-size: 11.5pt; line-height: 1.5;
       color: #1f2328; margin: 0; }
h1 { font-size: 23pt; margin: 0 0 6pt; padding-bottom: 6pt; border-bottom: 2px solid #d0d7de; }
h2 { font-size: 15.5pt; margin: 22pt 0 8pt; padding-top: 10pt; border-top: 4px solid #57606a;
     break-after: avoid; }
h1 + h2 { margin-top: 10pt; }
h3 { font-size: 12.5pt; margin: 14pt 0 6pt; color: #0b4f9c; break-after: avoid; }
p { margin: 6pt 0; }
ul, ol { margin: 4pt 0; padding-left: 18pt; }
li { margin: 0 0 6pt; }
li > p { margin: 0; }
strong { color: #000; }
hr { border: 0; border-top: 1px dashed #c4c9cf; margin: 12pt 0; }
code { font-family: "Cascadia Mono", Consolas, monospace; font-size: 9.8pt;
       background: #eff1f3; padding: 1px 4px; border-radius: 3px; }
pre { background: #f6f8fa; border: 1px solid #d8dee4; border-radius: 5px; padding: 8pt 10pt;
      margin: 6pt 0 10pt; white-space: pre-wrap; word-break: break-word; break-inside: avoid; }
pre code { background: none; padding: 0; font-size: 9.3pt; line-height: 1.4; }
table { border-collapse: collapse; margin: 8pt 0; font-size: 9.5pt; }
th, td { border: 1px solid #d0d7de; padding: 4pt 7pt; text-align: left; vertical-align: top; }
th { background: #f0f3f6; }
/* the page wrapper is a table too: keep the body font size */
table.page { font-size: inherit; margin: 0; }
"""

LIGHT = HtmlFormatter(style="default").get_style_defs("pre")

# GitHub-dark palette; print-color-adjust keeps backgrounds, and the html background
# fills the page margins too, so there's no white frame around each page
DARK = """
html, body { background: #0d1117; -webkit-print-color-adjust: exact; print-color-adjust: exact; }
body { color: #f0f3f6; }
h1 { border-bottom-color: #30363d; color: #ffa657; }
h2 { border-top-color: #8b949e; color: #ffa657; }
h3 { color: #79c0ff; }
strong { color: #ffffff; }
a { color: #6cb6ff; }
hr { border-top-color: #3d444d; }
code { background: #2d333b; color: #ffffff; }
pre { background: #161b22; border-color: #30363d; }
th, td { border-color: #3d444d; }
th { background: #161b22; }
""" + HtmlFormatter(style="github-dark").get_style_defs("pre") + \
    "\npre, pre code { background: #161b22 !important; }"


def convert(md_path: Path, pdf_path: Path, theme: str):
    md = MarkdownIt("commonmark", {"highlight": highlight_code}).enable("table")
    body = md.render(md_path.read_text(encoding="utf-8"))
    title = html.escape(md_path.stem)
    page = f"<!doctype html><html><head><meta charset='utf-8'><title>{title}</title>" \
           f"<style>{CSS}{DARK if theme == 'dark' else LIGHT}</style></head><body>"            f"<table class='page'><thead><tr><td></td></tr></thead><tfoot><tr><td></td></tr></tfoot>"            f"<tbody><tr><td>{body}</td></tr></tbody></table></body></html>"
    pdf_path.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory() as tmp:
        html_file = Path(tmp) / f"{md_path.stem}.html"
        html_file.write_text(page, encoding="utf-8")
        subprocess.run([CHROME, "--headless=new", "--disable-gpu", "--no-pdf-header-footer",
                        f"--user-data-dir={Path(tmp) / 'profile'}",
                        f"--print-to-pdf={pdf_path}", html_file.as_uri()],
                       check=True, capture_output=True)
    print(f"{md_path} -> {pdf_path}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description="Convert notes Markdown files to PDF.")
    parser.add_argument("files", nargs="*", type=Path, help="Markdown files (default: notes/*.md)")
    parser.add_argument("--theme", choices=["dark", "light"], default="dark")
    parser.add_argument("--out", type=Path, default=Path("notes/pdf"), help="output folder")
    args = parser.parse_args()

    sources = args.files or sorted(Path("notes").glob("*.md"))
    suffix = "-light" if args.theme == "light" else ""
    for src in sources:
        convert(src, (args.out / f"{src.stem}{suffix}.pdf").resolve(), args.theme)
