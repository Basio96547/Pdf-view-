import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

vi.mock("pdfjs-dist", () => ({
    GlobalWorkerOptions: {},
    PasswordResponses: {},
    TextLayer: vi.fn(),
    getDocument: vi.fn(),
}));

beforeEach(() => {
    vi.resetModules();
    for (const name of [
        "onresize", "onRenderPage", "isTextSelected", "getDocumentOutline",
        "abortDocumentOutline", "toggleTextLayerVisibility", "loadDocument", "updateInsets",
    ]) {
        vi.stubGlobal(name, undefined);
    }
});

afterEach(() => {
    vi.unstubAllGlobals();
});

describe("full screen margins", () => {
    it("pads the page column by the insets and keeps the page in place", async () => {
        const pages = {
            style: {
                paddingLeft: "0px", paddingTop: "40px", paddingRight: "0px", paddingBottom: "30px",
                setProperty() {},
            },
        };
        const scrollBy = vi.fn();
        vi.stubGlobal("document", {
            getElementById: (id) => ({ pages, ocr: { hidden: true } })[id],
        });
        vi.stubGlobal("devicePixelRatio", 2);
        vi.stubGlobal("scrollBy", scrollBy);
        vi.stubGlobal("scrollY", 0);
        vi.stubGlobal("channel", {
            getInsetLeft: () => 40,
            getInsetTop: () => 0,
            getInsetRight: () => 20,
            getInsetBottom: () => 0,
        });

        await import("./index.js");
        globalThis.updateInsets();

        expect(pages.style.paddingLeft).toBe("20px");
        expect(pages.style.paddingTop).toBe("0px");
        expect(pages.style.paddingRight).toBe("10px");
        expect(pages.style.paddingBottom).toBe("0px");
        expect(scrollBy).toHaveBeenCalledWith(20, -40);
    });

    it("ignores page requests before a document is open", async () => {
        vi.stubGlobal("document", {
            getElementById: (id) => ({ pages: { style: {} }, ocr: { hidden: true } })[id],
        });
        vi.stubGlobal("channel", { getPage: vi.fn() });

        await import("./index.js");
        globalThis.onRenderPage(0);

        expect(globalThis.channel.getPage).not.toHaveBeenCalled();
    });
});
