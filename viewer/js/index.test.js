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

describe("text layer alignment on resize", () => {
    it.each([
        { width: 900, height: 1200, translation: "170px 240px" },
        { width: 300, height: 1200, translation: "5px 240px" },
        { width: 900, height: 400, translation: "170px 5px" },
        { width: 300, height: 400, translation: "5px 5px" },
    ])("keeps the text aligned with a $width x $height page", async ({ width, height, translation }) => {
        const padding = {
            paddingLeft: "20px",
            paddingRight: "10px",
            paddingTop: "40px",
            paddingBottom: "30px",
        };
        const canvas = {
            clientWidth: width + 30,
            clientHeight: height + 70,
            style: { width: `${width}px`, height: `${height}px`, ...padding },
        };
        const textLayer = { style: {} };
        const ocrLayer = { style: {} };
        vi.stubGlobal("document", {
            body: { clientWidth: 600, clientHeight: 800 },
            getElementById: (id) => ({ content: canvas, text: textLayer, ocr: ocrLayer, container: {} })[id],
        });
        vi.stubGlobal("getComputedStyle", () => canvas.style);

        await import("./index.js");
        globalThis.onresize();

        expect(textLayer.style.translate).toBe(translation);
        // Text recognized in pictures moves with the page too.
        expect(ocrLayer.style.translate).toBe(translation);
    });
});

describe("full screen margins", () => {
    it("drops the top margin in place and keeps the text aligned", async () => {
        const canvas = {
            clientWidth: 330,
            clientHeight: 470,
            style: {
                width: "300px", height: "400px",
                paddingLeft: "20px", paddingRight: "10px", paddingTop: "40px", paddingBottom: "30px",
            },
        };
        const textLayer = { style: {} };
        const ocrLayer = { style: {} };
        const scrollBy = vi.fn();
        vi.stubGlobal("document", {
            body: { clientWidth: 600, clientHeight: 800 },
            getElementById: (id) => ({ content: canvas, text: textLayer, ocr: ocrLayer, container: {} })[id],
        });
        vi.stubGlobal("getComputedStyle", () => canvas.style);
        vi.stubGlobal("devicePixelRatio", 2);
        vi.stubGlobal("scrollBy", scrollBy);
        vi.stubGlobal("channel", {
            getInsetLeft: () => 40,
            getInsetTop: () => 0,
            getInsetRight: () => 20,
            getInsetBottom: () => 0,
        });

        await import("./index.js");
        globalThis.updateInsets();

        expect(canvas.style.paddingTop).toBe("0px");
        expect(canvas.style.paddingBottom).toBe("0px");
        expect(scrollBy).toHaveBeenCalledWith(0, -40);
        expect(textLayer.style.translate).toBe("5px 0px");
        expect(ocrLayer.style.translate).toBe("5px 0px");
    });
});
