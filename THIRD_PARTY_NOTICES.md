# Third-party notices

## ecological-footprint calculator

Copyright (c) 2026 bin-bash-dev

Source: <https://github.com/bin-bash-dev/ecological-footprint>
Pinned commit: `0e03f8c0fec2e73f2c55072350a82bc74d20b69d`
License: MIT

The bundled calculator snapshot is located at `app/src/main/assets/calculator/` and includes the upstream `LICENSE` file. The local WebView host injects a small runtime polyfill for `Object.hasOwn` for Chromium 92 compatibility; the upstream files themselves are unmodified.

```text
MIT License

Copyright (c) 2026 bin-bash-dev

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

## Reference projects

KioskKnight, WebView Kiosk, FreeKiosk, mrugacz95/kiosk were reviewed for design patterns only; no source code was copied. See `docs/REFERENCES.md` for links and the specific ideas adopted.
