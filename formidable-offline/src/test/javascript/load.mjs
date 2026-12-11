import {readFileSync} from 'node:fs';
import vm from 'node:vm';
import {fileURLToPath} from 'node:url';

// The scripts are classic browser scripts (no module syntax): run one in a bare context with a CommonJS "module", the way a
// browser would run it with no document, and return what it exports.
export function loadScript(relative, globals = {}) {
  const file = fileURLToPath(new URL('../../main/resources/javascript/' + relative, import.meta.url));
  const sandbox = {module: {exports: {}}, URL, console, ...globals};
  sandbox.globalThis = sandbox;
  vm.runInNewContext(readFileSync(file, 'utf8'), sandbox, {filename: file});
  return sandbox.module.exports;
}

// objects built inside the script's own context have another Object prototype: compare plain copies
export const plain = (value) => JSON.parse(JSON.stringify(value));
