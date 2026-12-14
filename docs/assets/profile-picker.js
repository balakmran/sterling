// A profile picker above the profile tables on the Configuration page: pick LENIENT, STANDARD or
// STRICT to bold where it differs from STANDARD, or to show only the rows that differ. The tables
// stay plain Markdown, so GitHub, raw fetches and a page without JavaScript show them unchanged.
(() => {
  "use strict";

  // The headings whose first table gets the picker. DocsTest checks each is a heading on the
  // Configuration page with a column per profile.
  const TABLES = ["profile-defaults", "what-fails-the-build"];
  const NAMES = ["LENIENT", "STANDARD", "STRICT"];

  // The profile last picked, shared by every table on every page. Storage can be unavailable.
  const KEY = "sterling.docs.profile";
  const EVENT = "stl:profile";

  function storedProfile() {
    try {
      const value = localStorage.getItem(KEY);
      return NAMES.includes(value) ? value : "STANDARD";
    } catch {
      return "STANDARD";
    }
  }

  function pickProfile(name) {
    try {
      localStorage.setItem(KEY, name);
    } catch {
      // Not remembered; the tables still follow the pick until the next load.
    }
    document.dispatchEvent(new CustomEvent(EVENT, { detail: name }));
  }

  // Calls fn on each pick for as long as node is on the page; instant navigation replaces it.
  function onProfile(node, fn) {
    const handler = (event) => {
      if (node.isConnected) {
        fn(event.detail);
      } else {
        document.removeEventListener(EVENT, handler);
      }
    };
    document.addEventListener(EVENT, handler);
  }

  function el(tag, attributes, ...children) {
    const node = document.createElement(tag);
    for (const [name, value] of Object.entries(attributes || {})) {
      node.setAttribute(name, value);
    }
    node.append(...children);
    return node;
  }

  // Text with `code` spans, as the guide writes it.
  function rich(text) {
    return text.split(/`([^`]+)`/).map((part, i) => (i % 2 ? el("code", {}, part) : part));
  }

  function segmented(label, onPick) {
    const group = el("div", { class: "stl-seg", role: "group", "aria-label": label });
    const buttons = NAMES.map((name) => {
      const button = el("button", { type: "button", "data-profile": name }, name);
      button.addEventListener("click", () => onPick(name));
      group.append(button);
      return button;
    });
    group.show = (name) =>
      buttons.forEach((b) => b.setAttribute("aria-pressed", String(b.dataset.profile === name)));
    return group;
  }

  // The first table between the heading and the next one.
  function tableUnder(id) {
    const heading = document.getElementById(id);
    for (let node = heading && heading.nextElementSibling; node; node = node.nextElementSibling) {
      if (node.tagName === "H2") {
        return null;
      }
      const table = node.matches("table") ? node : node.querySelector("table");
      if (table) {
        return table;
      }
    }
    return null;
  }

  function enhance(table) {
    const head = table.tHead && table.tHead.rows[0];
    const body = table.tBodies[0];
    if (!head || !body) {
      return;
    }
    const columns = {};
    Array.from(head.cells).forEach((cell, index) => {
      const match = cell.textContent.match(/\b(LENIENT|STANDARD|STRICT)\b/);
      if (match) {
        columns[match[1]] = index;
      }
    });
    if (NAMES.some((name) => columns[name] === undefined)) {
      return;
    }
    table.setAttribute("data-stl-matrix", "");

    const rows = Array.from(body.rows);
    const text = (row, index) => row.cells[index].textContent.trim();
    // Break points after each dot, which narrow screens use.
    for (const code of body.querySelectorAll("td:first-child > code:only-child")) {
      const parts = code.textContent.split(/(?<=\.)/);
      code.replaceChildren(...parts.flatMap((part, i) => (i ? [el("wbr"), part] : [part])));
    }
    let differing = 0;
    for (const row of rows) {
      const values = NAMES.map((name) => text(row, columns[name]));
      if (values.every((value) => value === values[0])) {
        row.setAttribute("data-stl-same", "");
      } else {
        differing++;
      }
    }

    // "Setting" or "Finding": what each row is, for the toggle's label.
    const noun = head.cells[0].textContent.trim().toLowerCase();
    const only = el("input", { type: "checkbox" });
    only.addEventListener("change", () => table.toggleAttribute("data-stl-only", only.checked));
    const note = el("p", { class: "stl-note", "aria-live": "polite" });
    const seg = segmented("Profile to highlight", pickProfile);
    // Above the table, outside its horizontal scroll, so the controls stay in view on a phone.
    (table.closest(".md-typeset__scrollwrap") || table).before(
      el(
        "div",
        { class: "stl-controls" },
        seg,
        el("label", { class: "stl-toggle" }, only, ` Show only the ${differing} ${noun}s that differ`),
        note,
      ),
    );

    const show = (name) => {
      seg.show(name);
      const picked = columns[name];
      const base = columns.STANDARD;
      for (const row of [head, ...rows]) {
        Array.from(row.cells).forEach((cell, index) => {
          const profileColumn = Object.values(columns).includes(index);
          cell.toggleAttribute("data-stl-picked", index === picked);
          // Narrow screens keep the first column, STANDARD and the picked profile.
          cell.toggleAttribute(
            "data-stl-narrow-hide",
            profileColumn && index !== picked && index !== base,
          );
          cell.toggleAttribute(
            "data-stl-changed",
            row !== head && index === picked && picked !== base && text(row, index) !== text(row, base),
          );
        });
      }
      note.replaceChildren(
        ...(name === "STANDARD"
          ? rich("`STANDARD` is the default. Pick another profile to see what it changes.")
          : rich(`The \`${name}\` values in bold differ from \`STANDARD\`, the default.`)),
      );
    };
    show(storedProfile());
    onProfile(table, show);
  }

  function enhanceAll() {
    for (const id of TABLES) {
      const table = tableUnder(id);
      if (table && !table.hasAttribute("data-stl-matrix")) {
        enhance(table);
      }
    }
  }

  // Instant navigation swaps the page's content in place, so watch for new content.
  let queued = false;
  const schedule = () => {
    if (!queued) {
      queued = true;
      requestAnimationFrame(() => {
        queued = false;
        enhanceAll();
      });
    }
  };
  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", schedule);
  } else {
    schedule();
  }
  new MutationObserver(schedule).observe(document.documentElement, { childList: true, subtree: true });
})();
