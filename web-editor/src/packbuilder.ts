// In-browser port of core's pack builder, used for the offline "Download project" export. Produces the same file
// layout as the server (fonts, textures, items/cursor_hand.json, pack.mcmeta). Textures are processed through a
// canvas (visible width, opacity variants, tiles). Deterministic for the same inputs apart from PNG re-encoding,
// which the browser performs; the server build is authoritative for SHA-1 stable packs.
import { layout, type Placed, type Viewport, carrierOriginY } from "./layout";
import { Allocator, ASCENT_BASE, decompose, glyphAdvance, glyphKey, jsonEscape, QUARTERS, textAdvance, type Lock } from "./glyphs";
import { flatten, type Doc, type Element, type ImageMeta } from "./model";
import { ZipWriter } from "./zip";

export interface DecodedImage { key: string; width: number; height: number; frames: number; direction: "vertical" | "horizontal"; pixels: ImageData; dataUrl: string }

export interface BuildInput {
  namespace: string;
  docs: Doc[];
  images: Record<string, DecodedImage>;
  viewport: Viewport;
  scaleSteps: number[];
  maxGlyphHeight: number;
  lock?: Lock;
  cursorImage?: string;
}

export interface BuildOutput { zip: Uint8Array; lock: Lock; providers: number; textures: number; warnings: string[] }

interface Provider { texture: string; height: number; ascent: number; chars: Map<number, number> }

function visibleWidth(img: DecodedImage, frame: number, rowFrom: number, rows: number): number {
  const fw = img.direction === "horizontal" ? img.width / img.frames : img.width;
  const fh = img.direction === "vertical" ? img.height / img.frames : img.height;
  const x0 = img.direction === "horizontal" ? frame * fw : 0;
  const y0 = (img.direction === "vertical" ? frame * fh : 0) + rowFrom;
  const data = img.pixels.data;
  for (let x = fw - 1; x >= 0; x--) {
    for (let y = 0; y < rows; y++) {
      const idx = ((y0 + y) * img.width + x0 + x) * 4 + 3;
      if ((data[idx] ?? 0) !== 0) return x + 1;
    }
  }
  return 0;
}

function frameHeight(img: DecodedImage): number {
  return img.direction === "vertical" ? img.height / img.frames : img.height;
}

function frameWidth(img: DecodedImage): number {
  return img.direction === "horizontal" ? img.width / img.frames : img.width;
}

/** Re-encodes a region of an image (optionally with an opacity factor) to PNG bytes through a canvas. */
async function encodeTexture(img: DecodedImage, opacityPct: number, tile?: { srcY0: number; srcH: number }): Promise<Uint8Array> {
  const fw = frameWidth(img);
  const outH = tile ? tile.srcH * img.frames : img.height;
  const outW = tile ? fw : img.width;
  const canvas = document.createElement("canvas");
  canvas.width = outW;
  canvas.height = outH;
  const ctx = canvas.getContext("2d")!;
  const src = document.createElement("canvas");
  src.width = img.width;
  src.height = img.height;
  src.getContext("2d")!.putImageData(img.pixels, 0, 0);
  if (tile) {
    for (let f = 0; f < img.frames; f++) {
      const fx = img.direction === "horizontal" ? f * fw : 0;
      const fy = (img.direction === "vertical" ? f * frameHeight(img) : 0) + tile.srcY0;
      ctx.drawImage(src, fx, fy, fw, tile.srcH, 0, f * tile.srcH, fw, tile.srcH);
    }
  } else {
    ctx.drawImage(src, 0, 0);
  }
  if (opacityPct !== 100) {
    const d = ctx.getImageData(0, 0, outW, outH);
    for (let i = 3; i < d.data.length; i += 4) d.data[i] = Math.round((d.data[i] ?? 0) * opacityPct / 100);
    ctx.putImageData(d, 0, 0);
  }
  const blob: Blob = await new Promise((resolve, reject) => canvas.toBlob((b) => (b ? resolve(b) : reject(new Error("png encode failed"))), "image/png"));
  return new Uint8Array(await blob.arrayBuffer());
}

export async function buildPack(input: BuildInput): Promise<BuildOutput> {
  const allocator = new Allocator(input.lock);
  const warnings: string[] = [];
  const providers = new Map<string, Provider>();
  const spaces = new Set<number>();
  const textFonts = new Map<string, { ascent: number; height: number }>();
  const textures = new Map<string, { image: DecodedImage; opacity: number; tile?: { srcY0: number; srcH: number } }>();
  const ns = input.namespace;

  const requireGlyph = (image: DecodedImage, textureName: string, height: number, ascent: number, frame: number, opacity: number,
                        tile?: { srcY0: number; srcH: number }): void => {
    const key = glyphKey(textureName.replace(/_o\d+$/, ""), height, ascent, frame, opacity);
    const cp = allocator.glyph(key);
    const pk = `${textureName}@${height}@${ascent}`;
    const p = providers.get(pk) ?? { texture: textureName, height, ascent, chars: new Map() };
    p.chars.set(frame, cp);
    providers.set(pk, p);
    textures.set(textureName, tile ? { image, opacity, tile } : { image, opacity });
  };

  const requireSpaces = (quarters: number): void => {
    for (const step of decompose(quarters)) {
      spaces.add(step);
      allocator.space(step);
    }
  };

  const images = input.images;
  const sizes = (k: string) => {
    const img = images[k];
    return img ? { width: frameWidth(img), height: frameHeight(img) } : undefined;
  };

  for (const doc of input.docs) {
    const carrier = doc.type === "screen" ? (doc.carrier === "TITLE" ? "TITLE" : "BOSSBAR")
      : (doc.carrier && doc.carrier !== "AUTO" ? doc.carrier : "BOSSBAR");
    const vertical = carrier === "BOSSBAR" ? "TOP" : carrier === "ACTION_BAR" ? "BOTTOM" : "CENTER";
    const origin = carrierOriginY(carrier, input.viewport);
    const elements: Element[] = [...doc.elements];
    if (doc.type === "screen" && doc.background?.image) {
      elements.unshift({ id: "__background", type: "image", image: doc.background.image, anchor: "CENTER", z: -999 });
    }
    const placed: Placed[] = layout(elements, input.viewport, vertical, sizes, input.scaleSteps);
    const center = Math.floor(input.viewport.width / 2);
    for (const p of placed) {
      const e = p.element;
      const scale = origin.scale;
      if (e.type === "image" || (e.type === "button" && e.image)) {
        const key = e.type === "image" ? e.image : e.image!;
        const img = images[key];
        if (!img) {
          warnings.push(`${doc.id}#${e.id}: image '${key}' not loaded`);
          continue;
        }
        const renderedH = Math.max(1, Math.round(p.height / scale));
        const opacity = Math.max(1, Math.round(((e.type === "image" ? e.opacity : e.opacity) ?? 1) * 100));
        const topUnits = Math.round((p.y - origin.y) / scale);
        const fh = frameHeight(img);
        const tiles: { srcY0: number; srcH: number; renderedH: number }[] = [];
        if (renderedH <= input.maxGlyphHeight) {
          tiles.push({ srcY0: 0, srcH: fh, renderedH });
        } else {
          const s = renderedH / fh;
          const tileSrcH = Math.max(1, Math.floor(input.maxGlyphHeight / s));
          let y = 0, done = 0;
          while (y < fh) {
            const h = Math.min(tileSrcH, fh - y);
            const last = y + h >= fh;
            const rendered = Math.max(1, Math.min(input.maxGlyphHeight, last ? renderedH - done : Math.round(h * s)));
            tiles.push({ srcY0: y, srcH: h, renderedH: rendered });
            done += rendered;
            y += h;
          }
        }
        const naturalW = Math.max(1, Math.round(frameWidth(img) * renderedH / fh));
        const copies = frameWidth(img) === 1 && Math.round(p.width / scale) !== naturalW ? Math.max(1, Math.ceil(p.width / scale / naturalW)) : 1;
        let yUnits = topUnits;
        for (const t of tiles) {
          const ascent = ASCENT_BASE - yUnits;
          if (ascent > t.renderedH) {
            warnings.push(`${doc.id}#${e.id}: above the ${carrier} carrier reach`);
            break;
          }
          const tiled = tiles.length > 1;
          const baseName = tiled ? `${key}__t${t.srcY0}_${t.srcH}` : key;
          const textureName = opacity === 100 ? baseName : `${baseName}_o${opacity}`;
          const frameCount = img.frames;
          for (let frame = 0; frame < (e.type === "image" && e.animation ? frameCount : 1); frame++) {
            requireGlyph(img, textureName, t.renderedH, ascent, frame, opacity, tiled ? { srcY0: t.srcY0, srcH: t.srcH } : undefined);
          }
          const visible = visibleWidth(img, 0, t.srcY0, t.srcH);
          const adv = glyphAdvance(visible, t.renderedH, t.srcH);
          const startQ = ((p.x - center) * QUARTERS) / scale;
          for (let i = 0; i < copies; i++) {
            requireSpaces(Math.round(startQ + i * naturalW * QUARTERS));
            requireSpaces(-adv * QUARTERS);
          }
          yUnits += t.renderedH;
        }
      }
      if (e.type === "text" || (e.type === "button" && e.label)) {
        const text = e.type === "text" ? e.text : e.label!.text;
        const top = e.type === "text" ? p.y : p.y + Math.floor((p.height - 8 * scale) / 2);
        const topUnits = Math.round((top - origin.y) / scale);
        const ascent = ASCENT_BASE - topUnits;
        if (ascent > 8) {
          warnings.push(`${doc.id}#${e.id}: text above the ${carrier} carrier reach`);
          continue;
        }
        textFonts.set(`a${ascent < 0 ? "m" + -ascent : ascent}_h8`, { ascent, height: 8 });
        const width = textAdvance(text.replace(/<lang:[^>]+>|\{var:[^}]+\}/g, "xxxx"), 8, (e.type === "text" ? e.bold : e.label?.bold) ?? false);
        requireSpaces(((p.x - center) * QUARTERS) / scale);
        requireSpaces(-width * QUARTERS);
      }
    }
  }
  // the cursor: one glyph per pixel row of the viewport (as the server does)
  if (input.cursorImage && images[input.cursorImage]) {
    const img = images[input.cursorImage]!;
    const h = frameHeight(img);
    for (let top = -64; top <= input.viewport.height + 64; top++) {
      const ascent = ASCENT_BASE + 12 - 9 - top;
      if (ascent <= h) requireGlyph(img, input.cursorImage, h, ascent, 0, 100);
    }
    for (let e = 0; e <= 12; e++) { spaces.add(1 << e); spaces.add(-(1 << e)); allocator.space(1 << e); allocator.space(-(1 << e)); }
  }

  const zip = new ZipWriter();
  for (const [name, t] of textures) {
    zip.add(`assets/${ns}/textures/font/${name}.png`, await encodeTexture(t.image, t.opacity, t.tile));
  }
  const uiProviders = [...providers.values()].sort((a, b) => a.texture.localeCompare(b.texture) || a.height - b.height || a.ascent - b.ascent).map((p) => {
    const tex = textures.get(p.texture)!;
    const frames = tex.image.frames;
    const vertical = tex.tile ? true : tex.image.direction === "vertical";
    const chars: string[] = [];
    if (vertical) {
      for (let f = 0; f < frames; f++) chars.push(p.chars.has(f) ? String.fromCodePoint(p.chars.get(f)!) : "\u0000");
    } else {
      let row = "";
      for (let f = 0; f < frames; f++) row += p.chars.has(f) ? String.fromCodePoint(p.chars.get(f)!) : "\u0000";
      chars.push(row);
    }
    return { type: "bitmap", file: `${ns}:font/${p.texture}.png`, height: p.height, ascent: p.ascent, chars };
  });
  zip.add(`assets/${ns}/font/ui.json`, asciiJson({ providers: uiProviders }));
  const advances: Record<string, number> = {};
  for (const q of [...spaces].sort((a, b) => a - b)) advances[String.fromCodePoint(allocator.space(q))] = q / QUARTERS;
  zip.add(`assets/${ns}/font/space.json`, asciiJson({ providers: [{ type: "space", advances }] }));
  const asciiRows = ASCII_ROWS;
  for (const [name, v] of textFonts) {
    zip.add(`assets/${ns}/font/text/${name}.json`, asciiJson({ providers: [{ type: "bitmap", file: "minecraft:font/ascii.png", height: v.height, ascent: v.ascent, chars: asciiRows }] }));
  }
  zip.add(`assets/${ns}/items/cursor_hand.json`, asciiJson({ model: { type: "minecraft:empty" } }));
  zip.add("pack.mcmeta", asciiJson({ pack: { description: `${ns} generated pack (browser build)`, pack_format: 97, min_format: [97, 1], max_format: [97, 1] } }));
  return { zip: zip.toBytes(), lock: allocator.lock(), providers: providers.size, textures: textures.size, warnings };
}

/** JSON with every non-ASCII char escaped, like the server's font files. */
export function asciiJson(value: unknown): string {
  return JSON.stringify(value, null, 2).replace(/[\u007f-￿]/g, (c) => jsonEscape(c.charCodeAt(0))) + "\n";
}

// The vanilla ascii.png grid (16 rows x 16 chars), identical to core/src/main/resources/uiforge/font/ascii_chars.json.
export const ASCII_ROWS: string[] = [
  "\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000",
  "\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000",
  " !\"#$%&'()*+,-./",
  "0123456789:;<=>?",
  "@ABCDEFGHIJKLMNO",
  "PQRSTUVWXYZ[\\]^_",
  "`abcdefghijklmno",
  "pqrstuvwxyz{|}~\u0000",
  "\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000",
  "\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u00a3\u0000\u0000\u0192",
  "\u0000\u0000\u0000\u0000\u0000\u0000\u00aa\u00ba\u0000\u0000\u00ac\u0000\u0000\u0000\u00ab\u00bb",
  "\u2591\u2592\u2593\u2502\u2524\u2561\u2562\u2556\u2555\u2563\u2551\u2557\u255d\u255c\u255b\u2510",
  "\u2514\u2534\u252c\u251c\u2500\u253c\u255e\u255f\u255a\u2554\u2569\u2566\u2560\u2550\u256c\u2567",
  "\u2568\u2564\u2565\u2559\u2558\u2552\u2553\u256b\u256a\u2518\u250c\u2588\u2584\u258c\u2590\u2580",
  "\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u2205\u2208\u0000",
  "\u2261\u00b1\u2265\u2264\u2320\u2321\u00f7\u2248\u00b0\u2219\u0000\u221a\u207f\u00b2\u25a0\u0000",
];

export type { ImageMeta };
