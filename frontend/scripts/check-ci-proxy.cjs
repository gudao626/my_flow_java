// 只验证代理协议，不启动服务、不访问真实 GitHub 或模型。
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const ts = require("typescript");

function loadTs(relativePath, dependencies = {}) {
  const source = fs.readFileSync(path.join(__dirname, "..", relativePath), "utf8");
  const compiled = ts.transpileModule(source, {
    compilerOptions: { module: ts.ModuleKind.CommonJS, target: ts.ScriptTarget.ES2022 },
  }).outputText;
  const module = { exports: {} };
  new Function("require", "module", "exports", compiled)(
    (name) => {
      if (!(name in dependencies)) throw new Error(`Unexpected import: ${name}`);
      return dependencies[name];
    }, module, module.exports,
  );
  return module.exports;
}

async function checkRoute({ file, endpoint, key, idKey, sample }) {
  const backend = loadTs("src/server/java-backend.ts");
  const route = loadTs(file, { "@/server/java-backend": backend });
  const originalFetch = global.fetch;
  const originalBackend = process.env.AGENT_BACKEND_URL;
  process.env.AGENT_BACKEND_URL = "http://backend.test";
  const calls = [];
  let reply = () => Response.json({ success: true, data: { items: [], total: 0 } });
  global.fetch = async (url, init) => { calls.push({ url, init }); return reply(); };
  const get = (query) => route.GET(new Request(`http://localhost/api/local-ci?${query}`));
  const post = (body) => route.POST(new Request("http://localhost/api/local-ci", {
    method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(body),
  }));
  try {
    assert.equal((await get(`${idKey}=invalid`)).status, 400);
    assert.equal(calls.length, 0);
    const page = await get(new URLSearchParams({ limit: "5", offset: "5", [key]: sample }));
    assert.deepEqual(await page.json(), { items: [], total: 0 });
    assert.equal(new URL(calls[0].url).pathname, endpoint);
    assert.equal(new URL(calls[0].url).searchParams.get(key), sample);
    assert.equal(new URL(calls[0].url).searchParams.get("offset"), "5");
    assert.equal(calls[0].init.cache, "no-store");

    const id = "11111111-1111-4111-8111-111111111111";
    await get(`${idKey}=${id}`);
    assert.equal(calls.at(-1).url, `http://backend.test${endpoint}/${id}`);
    const before = calls.length;
    for (const body of [null, {}, { [key]: " " }]) assert.equal((await post(body)).status, 400);
    assert.equal(calls.length, before);
    await post({ [key]: sample });
    assert.equal(calls.at(-1).init.method, "POST");
    assert.equal(calls.at(-1).url, `http://backend.test${endpoint}`);
    assert.deepEqual(JSON.parse(calls.at(-1).init.body), { [key]: sample });

    reply = () => Response.json({ success: false, errorMsg: "报告不存在" }, { status: 404 });
    const missing = await get(`${idKey}=${id}`);
    assert.equal(missing.status, 404);
    assert.deepEqual(await missing.json(), { detail: "报告不存在" });
    console.log(`${endpoint} proxy checks passed: validation, filtering, detail, Result unwrap, POST, errors.`);
  } finally {
    global.fetch = originalFetch;
    if (originalBackend === undefined) delete process.env.AGENT_BACKEND_URL;
    else process.env.AGENT_BACKEND_URL = originalBackend;
  }
}

async function main() {
  await checkRoute({ file: "src/app/api/local-ci/route.ts", endpoint: "/api/ci/diagnoses",
    key: "job_url", idKey: "diagnosis_id", sample: "https://github.com/o/r/actions/runs/1/job/2" });
  await checkRoute({ file: "src/app/api/local-issues/route.ts", endpoint: "/api/issues/triages",
    key: "issue_url", idKey: "triage_id", sample: "https://github.com/o/r/issues/12" });
}
main().catch((error) => { console.error(error); process.exitCode = 1; });
