import { parse, parseAllDocuments } from "yaml";

export function parseYamlObject(content) {
  const value = parse(String(content ?? ""));
  if (!value || typeof value !== "object" || Array.isArray(value)) {
    throw new Error("expected YAML object");
  }
  return value;
}

export function parseYamlDocuments(content) {
  const documents = parseAllDocuments(String(content ?? ""));
  const parsed = [];
  for (const document of documents) {
    if (document.errors && document.errors.length > 0) {
      const first = document.errors[0];
      throw new Error(first?.message || "invalid YAML document");
    }
    const value = document.toJSON();
    if (value && typeof value === "object") {
      parsed.push(value);
    }
  }
  return parsed;
}
