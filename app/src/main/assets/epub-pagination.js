// Executed by the reader after the chapter and its stylesheets have loaded.
// Return chapter character offsets, so page numbers can change after reflow.
(() => {
    const root = document.documentElement;
    if (!root || !document.body || !root.clientWidth || !root.clientHeight) return false;
    if (document.fonts && document.fonts.status === "loading") return false;
    window.scrollTo(0, 0);

    // A numeric EPUB viewport describes a fixed-layout page. Fit the entire canvas,
    // preserving absolute positions and the aspect ratio of the original artwork.
    const fixed = document.querySelector('meta[name="origami-fixed"]');
    if (fixed) {
        const [width, height] = fixed.content.split(",").map(Number);
        const scale = Math.min(root.clientWidth / width, root.clientHeight / height);
        const x = (root.clientWidth - scale * width) / 2;
        const y = (root.clientHeight - scale * height) / 2;
        root.style.setProperty("columns", "auto", "important");
        root.style.setProperty("width", width + "px", "important");
        root.style.setProperty("height", height + "px", "important");
        root.style.setProperty("transform-origin", "0 0", "important");
        root.style.setProperty("transform", "translate(" + x + "px," + y + "px) scale(" + scale + ")", "important");
        window.origamiPage = () => {};
        return [0];
    }

    // Chromium maps legacy page-break-* to print breaks, which do not force a CSS column.
    // Read computed values before applying overrides so layout only has to run once.
    const breaks = [];
    for (const element of document.body.querySelectorAll("*")) {
        const computed = getComputedStyle(element);
        for (const property of ["break-before", "break-after", "break-inside"]) {
            const value = computed.getPropertyValue(property);
            if (/^(page|left|right|recto|verso|always)$/.test(value)) {
                breaks.push([element, property, "column"]);
            } else if (value === "avoid-page") {
                breaks.push([element, property, "avoid-column"]);
            }
        }
    }
    for (const [element, property, value] of breaks) element.style.setProperty(property, value, "important");

    const style = getComputedStyle(root);
    const vertical = style.writingMode.startsWith("vertical");
    const rtl = style.direction === "rtl";
    // clientWidth rounds to whole CSS pixels. On high-density displays that drifts by
    // several lines over a long chapter, so keep the fractional column size.
    const bounds = root.getBoundingClientRect();
    const step = vertical ? bounds.height : bounds.width;
    if (!step) return [];
    const extent = vertical ? root.scrollHeight : root.scrollWidth;
    const count = Math.max(1, Math.round(extent / step));
    if (count > 20000) return [];
    window.origamiPage = index => {
        const distance = (rtl ? -1 : 1) * index * step;
        window.scrollTo(vertical ? 0 : distance, vertical ? distance : 0);
    };

    const offsets = [0];
    if (count === 1) return offsets;
    const range = document.createRange();
    function page(rect) {
        const start = vertical ? rect.top : rect.left;
        const end = vertical ? rect.bottom : rect.right;
        return Math.floor(((rtl ? step - end : start) + 0.5) / step);
    }
    function mark(index, offset) {
        if (index > 0 && index < count && offsets[index] === undefined) offsets[index] = offset;
    }
    // Inspect each text run once. Only runs that cross a column boundary need a binary search.
    const nodes = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT | NodeFilter.SHOW_ELEMENT);
    let offset = 0;
    let previousBlock;
    let node;
    while ((node = nodes.nextNode())) {
        if (node.nodeType === Node.ELEMENT_NODE) {
            if (node.matches("img, svg, math, hr")) {
                mark(page(node.getBoundingClientRect()), offset++);
            }
            continue;
        }
        if (!node.length || node.parentElement.closest("style, script, rt, rp, svg, math, [hidden]")) continue;
        if (!node.data.trim()) continue;
        // Formatting spans should not introduce extra characters relative to the native reader.
        const block = node.parentElement.closest("p, div, h1, h2, h3, h4, h5, h6, li, section, td, pre, blockquote");
        if (previousBlock !== undefined && previousBlock !== block) ++offset;
        previousBlock = block;
        range.selectNodeContents(node);
        const rects = range.getClientRects();
        if (!rects.length) {
            offset += node.length;
            continue;
        }
        const first = page(rects[0]);
        const last = Math.min(count - 1, page(rects[rects.length - 1]));
        mark(first, offset);
        let low = 0;
        for (let column = Math.max(1, first + 1); column <= last; ++column) {
            let high = node.length;
            while (low < high) {
                const mid = Math.floor((low + high) / 2);
                range.setStart(node, mid);
                range.setEnd(node, mid + 1);
                if (page(range.getBoundingClientRect()) < column) low = mid + 1;
                else high = mid;
            }
            mark(column, offset + low);
        }
        offset += node.length;
    }
    // Decorative columns can consist entirely of CSS backgrounds or generated content.
    for (let i = 1; i < count; ++i) {
        offsets[i] = Math.max(offsets[i-1] + 1, offsets[i] || 0);
    }
    return offsets;
})()
