// The guide's diagrams pick their dark colours with @media (prefers-color-scheme: dark). In an
// <img>, a browser can answer that from its own or the system's setting rather than the site's
// light/dark toggle, so a diagram stays light on a page toggled dark. This reloads each one with
// its dark rules switched on or off to match the page. Without it, they follow the browser.
(() => {
  const DARK_RULES = /@media\s*\(\s*prefers-color-scheme:\s*dark\s*\)/g;
  const texts = new Map(); // the diagram's URL -> its SVG text, or null if it has no dark rules
  const themed = new Map(); // URL and scheme -> an object URL of the rewritten SVG

  const isDark = () => document.body.getAttribute("data-md-color-scheme") === "slate";

  const text = (url) => {
    if (!texts.has(url)) {
      texts.set(
        url,
        fetch(url)
          .then((response) => (response.ok ? response.text() : null))
          .then((svg) => (svg && svg.search(DARK_RULES) >= 0 ? svg : null))
          .catch(() => null),
      );
    }
    return texts.get(url);
  };

  async function theme(img, dark) {
    const url = img.dataset.stlDiagram || img.src;
    const key = `${url}#${dark ? "dark" : "light"}`;
    if (img.dataset.stlTheme === key) return;
    const svg = await text(url);
    // A toggle while the SVG loaded leaves the next run to theme it.
    if (svg === null || isDark() !== dark) return;
    if (!themed.has(key)) {
      const rewritten = svg.replace(DARK_RULES, dark ? "@media all" : "@media not all");
      themed.set(key, URL.createObjectURL(new Blob([rewritten], { type: "image/svg+xml" })));
    }
    img.dataset.stlDiagram = url;
    img.dataset.stlTheme = key;
    img.src = themed.get(key);
  }

  const themeAll = () => {
    const dark = isDark();
    document
      .querySelectorAll('.md-content img[src$=".svg"], .md-content img[data-stl-diagram]')
      .forEach((img) => theme(img, dark));
  };

  // The toggle changes an attribute on <body>; instant navigation swaps the page's content.
  let queued = false;
  const schedule = () => {
    if (!queued) {
      queued = true;
      requestAnimationFrame(() => {
        queued = false;
        themeAll();
      });
    }
  };
  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", schedule);
  } else {
    schedule();
  }
  new MutationObserver(schedule).observe(document.documentElement, {
    childList: true,
    subtree: true,
    attributes: true,
    attributeFilter: ["data-md-color-scheme"],
  });
})();
