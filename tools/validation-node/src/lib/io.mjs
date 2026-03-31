import fs from "node:fs";
import path from "node:path";

export function resolveRoot(root = ".") {
  const value = String(root ?? ".").trim() || ".";
  return path.isAbsolute(value) ? value : path.resolve(process.cwd(), value);
}

export function fileExists(filePath) {
  try {
    return fs.existsSync(filePath);
  } catch {
    return false;
  }
}

export function readText(filePath) {
  return fs.readFileSync(filePath, "utf8");
}

export function writeText(filePath, content) {
  const parent = path.dirname(filePath);
  fs.mkdirSync(parent, { recursive: true });
  fs.writeFileSync(filePath, content, "utf8");
}

export function readJson(filePath) {
  return JSON.parse(readText(filePath));
}

