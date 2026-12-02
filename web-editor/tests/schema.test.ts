// Shared validator contract: every vector in schema/test-vectors must agree with Ajv exactly as it agrees with the
// Java validator in core (SchemaValidatorTest). Run with `npm test`.
import { test } from "node:test";
import assert from "node:assert/strict";
import { readdirSync, readFileSync } from "node:fs";
import { join } from "node:path";
import { Ajv2020 } from "ajv/dist/2020.js";

const schemaDir = join(import.meta.dirname, "..", "..", "schema");
const schema = JSON.parse(readFileSync(join(schemaDir, "uiforge.schema.json"), "utf8"));

interface Vector {
  name: string;
  ref: string;
  valid: boolean;
  document: unknown;
}

const ajv = new Ajv2020({ allErrors: true, strict: true });
ajv.addKeyword("x-uiforge-schema-version");
ajv.addSchema(schema);

for (const file of readdirSync(join(schemaDir, "test-vectors")).filter((f: string) => f.endsWith(".json"))) {
  const vector = JSON.parse(readFileSync(join(schemaDir, "test-vectors", file), "utf8")) as Vector;
  test(`${file}: ${vector.name}`, () => {
    const validate = ajv.getSchema(`${schema.$id}${vector.ref}`);
    if (validate === undefined) {
      throw new Error(`unknown ref ${vector.ref}`);
    }
    const ok = validate(vector.document);
    assert.equal(ok, vector.valid, JSON.stringify(validate.errors, null, 2));
  });
}
