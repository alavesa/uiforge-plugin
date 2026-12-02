// Every YAML file of the annotated example project must validate against its schema definition.
import { test } from "node:test";
import assert from "node:assert/strict";
import { readdirSync, readFileSync, statSync } from "node:fs";
import { join, relative } from "node:path";
import { parse } from "yaml";
import { Ajv2020 } from "ajv/dist/2020.js";

const root = join(import.meta.dirname, "..", "..");
const schema = JSON.parse(readFileSync(join(root, "schema", "uiforge.schema.json"), "utf8"));
const ajv = new Ajv2020({ allErrors: true, strict: true });
ajv.addKeyword("x-uiforge-schema-version");
ajv.addSchema(schema);

/** Maps a project-relative path to the $defs entry it must satisfy (mirrors core's ProjectLayout). */
function refFor(path: string): string | undefined {
  if (path === "config.yml") return "#/$defs/configFile";
  if (path === "images.yml") return "#/$defs/imagesFile";
  if (path === "cursor.yml") return "#/$defs/cursorFile";
  if (path === "glyphs.lock.yml") return "#/$defs/glyphsLockFile";
  if (path.startsWith("screens/")) return "#/$defs/screenFile";
  if (path.startsWith("huds/")) return "#/$defs/hudFile";
  if (path.startsWith("lang/")) return "#/$defs/langFile";
  if (path.startsWith("players/")) return "#/$defs/playerFile";
  return undefined;
}

function* yamlFiles(dir: string): Generator<string> {
  for (const entry of readdirSync(dir)) {
    const full = join(dir, entry);
    if (statSync(full).isDirectory()) yield* yamlFiles(full);
    else if (entry.endsWith(".yml")) yield full;
  }
}

const project = join(root, "examples", "project");
for (const file of yamlFiles(project)) {
  const rel = relative(project, file);
  const ref = refFor(rel);
  test(`examples/project/${rel}`, () => {
    if (ref === undefined) throw new Error(`no schema mapping for ${rel}`);
    const validate = ajv.getSchema(`${schema.$id}${ref}`);
    if (validate === undefined) throw new Error(`unknown ref ${ref}`);
    const doc: unknown = parse(readFileSync(file, "utf8"));
    const ok = validate(doc);
    assert.equal(ok, true, JSON.stringify(validate.errors, null, 2));
    // the root schema (oneOf over all file kinds) must also accept it, exactly once
    const rootValidate = ajv.getSchema(schema.$id);
    if (rootValidate === undefined) throw new Error("root schema missing");
    assert.equal(rootValidate(doc), true, JSON.stringify(rootValidate.errors, null, 2));
  });
}
