"use strict";

const light = location.hash === "#light";
document.documentElement.dataset.theme = light ? "light" : "dark";
const palette = getComputedStyle(document.documentElement);
const color = name => palette.getPropertyValue(name).trim();
const terminal = new Terminal({
    cursorBlink: false,
    fontFamily: "monospace",
    fontSize: 14,
    scrollback: 3000,
    screenReaderMode: true,
    theme: {
        background: color("--background"),
        foreground: color("--ink"),
        cursor: color("--accent"),
        selectionBackground: color("--selection")
    },
    linkHandler: {
        activate() {}
    }
});
const fit = new FitAddon.FitAddon();
const container = document.getElementById("terminal");
terminal.loadAddon(fit);
terminal.open(container);
fit.fit();
terminal.onData(data => VpsDeskTerminal.send(data));
terminal.onResize(size => VpsDeskTerminal.resize(size.cols, size.rows));
new ResizeObserver(() => fit.fit()).observe(container);

window.terminalReceive = encoded => {
    const bytes = Uint8Array.from(atob(encoded), character => character.charCodeAt(0));
    terminal.write(bytes, () => VpsDeskTerminal.consumed());
};

const keys = {
    escape: "\x1b",
    tab: "\t",
    interrupt: "\x03",
    eof: "\x04",
    up: "A",
    down: "B",
    right: "C",
    left: "D"
};
const directions = ["up", "down", "right", "left"];
for (const button of document.querySelectorAll("[data-key]")) {
    button.addEventListener("click", () => {
        const key = button.dataset.key;
        const prefix = directions.includes(key) ? (terminal.modes.applicationCursorKeysMode ? "\x1bO" : "\x1b[") : "";
        terminal.input(prefix + keys[key], true);
        terminal.focus();
    });
}
document.getElementById("keyboard").addEventListener("click", () => terminal.focus());
VpsDeskTerminal.ready(terminal.cols, terminal.rows);
