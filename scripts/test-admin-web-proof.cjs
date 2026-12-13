const assert = require('node:assert/strict');
const crypto = require('node:crypto');
const fs = require('node:fs');
const vm = require('node:vm');
const path = require('node:path');
const source = fs.readFileSync(path.join(__dirname, '../datapath/admin_web.go'), 'utf8');
const start = source.indexOf('async function proof(');
const end = source.indexOf('function line(', start);
assert.ok(start >= 0 && end > start);
const proof = vm.runInNewContext(
  source.slice(start, end) + '\nproof;',
  {crypto: crypto.webcrypto, enc: new TextEncoder(),
   hex: b => Buffer.from(new Uint8Array(b)).toString('hex')},
);
(async () => {
  for (const iterations of [0, 120000]) {
    const salt = 'test-shizzi-salt', password = 'Local-Admin-é-123', nonce = 'test-nonce';
    const base = crypto.createHash('sha256').update(salt + ':' + password).digest('hex');
    const verifier = iterations ? crypto.pbkdf2Sync(base, salt, iterations, 32, 'sha256').toString('hex') : base;
    const expected = crypto.createHmac('sha256', verifier).update(nonce).digest('hex');
    assert.equal(await proof(salt, password, nonce, iterations), expected);
  }
  await assert.rejects(proof('salt', 'password', 'nonce', 1), /non prise en charge/);
  const script = source.match(/<script nonce="__SHIZZI_NONCE__">([\s\S]*?)<\/script>/);
  assert.ok(script);
  new vm.Script(script[1]); // Check the exact embedded script's syntax.
  console.log('Browser admin proof and embedded JavaScript syntax verified.');
})().catch(err => { console.error(err); process.exitCode = 1; });
