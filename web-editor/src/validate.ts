// Schema validation with precompiled Ajv validators (scripts/compile-schema.mjs): same schema document as the
// server, no runtime code generation (the page's CSP has no unsafe-eval).
import schema from "../../schema/uiforge.schema.json";
import { validateHud, validateScreen } from "./generated/validators.js";
import type { Doc, DocKind } from "./model";

export function validate(kind: DocKind, doc: Doc): string[] {
  const v = kind === "screen" ? validateScreen : validateHud;
  if (v(doc)) return [];
  return (v.errors ?? []).map((e) => `${e.instancePath || "(root)"}: ${e.message ?? "invalid"}`);
}

export const SCHEMA_VERSION: number = (schema as { "x-uiforge-schema-version": number })["x-uiforge-schema-version"];
