// Layout arithmetic for the continuous page column: which pages are on screen, which one counts
// as the current page, which ones to draw first, and where to scroll so a point stays put while
// zooming. Pages are numbered from 1; [top] and [bottom] give a page's edges in document pixels.

/**
 * The first and last page that overlap the band [viewTop, viewBottom], or null if none does.
 * Pages are stacked top to bottom, so a binary search finds the first one.
 * @param {number} count
 * @param {(page: number) => number} top
 * @param {(page: number) => number} bottom
 * @param {number} viewTop
 * @param {number} viewBottom
 * @returns {{first: number, last: number} | null}
 */
export function visibleRange(count, top, bottom, viewTop, viewBottom) {
    let low = 1;
    let high = count;
    let first = count + 1;
    while (low <= high) {
        const mid = (low + high) >> 1;
        if (bottom(mid) > viewTop) {
            first = mid;
            high = mid - 1;
        } else {
            low = mid + 1;
        }
    }
    if (first > count || top(first) >= viewBottom) {
        return null;
    }
    let last = first;
    while (last < count && top(last + 1) < viewBottom) {
        last++;
    }
    return { first, last };
}

/**
 * The page that fills most of the screen; at the very end of the document, the last page seen,
 * so a short last page can still become the current page.
 */
export function mostVisible(range, top, bottom, viewTop, viewBottom, atEnd) {
    if (atEnd) {
        return range.last;
    }
    let best = range.first;
    let bestShown = -1;
    for (let page = range.first; page <= range.last; page++) {
        const shown = Math.min(bottom(page), viewBottom) - Math.max(top(page), viewTop);
        if (shown > bestShown) {
            best = page;
            bestShown = shown;
        }
    }
    return best;
}

/**
 * Pages to draw, most wanted first: the current page, the rest of the screen, then one page
 * beyond each edge so scrolling shows a finished page.
 */
export function renderOrder(range, current, count) {
    const first = Math.max(1, range.first - 1);
    const last = Math.min(count, range.last + 1);
    const pages = [];
    for (let page = first; page <= last; page++) {
        pages.push(page);
    }
    const onScreen = (page) => page >= range.first && page <= range.last;
    return pages.sort((a, b) =>
        (a === current ? 0 : 1) - (b === current ? 0 : 1) ||
        (onScreen(a) ? 0 : 1) - (onScreen(b) ? 0 : 1) ||
        Math.abs(a - current) - Math.abs(b - current));
}

/** Whether a drawn page is far enough from the screen that its picture can be dropped. */
export function isFar(page, range, margin = 3) {
    return page < range.first - margin || page > range.last + margin;
}

/**
 * Scroll position that keeps the same point of a page under [focusX, focusY] (screen pixels)
 * after the page changed size.
 * @param {{rx: number, ry: number}} anchor the point as fractions of the page
 * @param {{left: number, top: number, width: number, height: number}} box the page after the change
 */
export function anchoredScroll(anchor, box, focusX, focusY) {
    return {
        x: box.left + anchor.rx * box.width - focusX,
        y: box.top + anchor.ry * box.height - focusY,
    };
}

/**
 * The page column's transform after zooming it by [ratio] about the point (qx, qy), given in the
 * column's own coordinates before any transform. Used while two fingers zoom, when the pages are
 * only scaled on screen and laid out again when the fingers lift.
 * @param {{scale: number, tx: number, ty: number}} transform maps a column point p to t + scale * p
 */
export function zoomTransform(transform, ratio, qx, qy) {
    return {
        scale: transform.scale * ratio,
        tx: ratio * transform.tx + (1 - ratio) * qx,
        ty: ratio * transform.ty + (1 - ratio) * qy,
    };
}
