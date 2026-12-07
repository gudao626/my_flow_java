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

async function checkKnowledge() {
  const backend = loadTs("src/server/java-backend.ts");
  const route = loadTs("src/app/api/local-knowledge/route.ts", { "@/server/java-backend": backend });
  const originalFetch = global.fetch;
  const calls = [];
  global.fetch = async (url, init) => { calls.push({ url, init }); return Response.json({ success: true, data: { status: "matched" } }); };
  try {
    const get = (query) => route.GET(new Request(`http://localhost/api/local-knowledge?${query}`));
    assert.equal((await get("document_id=invalid")).status, 400);
    assert.equal(calls.length, 0);
    const repo = "https://github.com/demo/myflow";
    const response = await get(new URLSearchParams({ action: "search", q: "启动后端 & port", repo_url: repo, limit: "5" }));
    assert.deepEqual(await response.json(), { status: "matched" });
    assert.equal(new URL(calls.at(-1).url).pathname, "/api/knowledge/search");
    assert.equal(new URL(calls.at(-1).url).searchParams.get("q"), "启动后端 & port");
    assert.equal(new URL(calls.at(-1).url).searchParams.get("repo_url"), repo);
    await get("limit=5&offset=10");
    assert.equal(new URL(calls.at(-1).url).pathname, "/api/knowledge/documents");
    assert.equal(new URL(calls.at(-1).url).searchParams.get("offset"), "10");
    const id = "11111111-1111-4111-8111-111111111111";
    await get(`document_id=${id}`);
    assert.equal(new URL(calls.at(-1).url).pathname, `/api/knowledge/documents/${id}`);
    const post = (body) => route.POST(new Request("http://localhost/api/local-knowledge", {
      method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(body),
    }));
    const before = calls.length;
    assert.equal((await post(null)).status, 400);
    assert.equal((await post({ title: "x", source_ref: "docs/x.md", content: " " })).status, 400);
    assert.equal(calls.length, before);
    const body = { title: "开发说明", source_ref: "docs/x.md", content: "后端监听8001" };
    await post(body);
    assert.deepEqual(JSON.parse(calls.at(-1).init.body), { ...body, repo_url: "" });
    await post({ ...body, repo_url: repo });
    assert.deepEqual(JSON.parse(calls.at(-1).init.body), { ...body, repo_url: repo });
    const activate = (body) => route.POST(new Request("http://localhost/api/local-knowledge?action=activate", {
      method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(body),
    }));
    const beforeActivate = calls.length;
    assert.equal((await activate({ document_id: "invalid" })).status, 400);
    assert.equal(calls.length, beforeActivate);
    await activate({ document_id: id, source_ref: "browser-cannot-choose-source" });
    assert.equal(new URL(calls.at(-1).url).pathname, `/api/knowledge/documents/${id}/activate`);
    assert.equal(calls.at(-1).init.method, "POST");
    assert.equal(calls.at(-1).init.body, undefined);
    console.log("Knowledge proxy checks passed: import validation, search encoding, list, detail, Result unwrap.");
  } finally { global.fetch = originalFetch; }
}

async function checkWorkflow() {
  const backend = loadTs("src/server/java-backend.ts");
  const route = loadTs("src/app/api/local-workflows/route.ts", { "@/server/java-backend": backend });
  const originalFetch = global.fetch;
  const calls = [];
  global.fetch = async (url, init) => { calls.push({ url, init }); return Response.json({ success: true, data: { status: "partial" } }); };
  try {
    assert.equal((await route.GET(new Request("http://localhost/api/local-workflows?run_id=invalid"))).status, 400);
    assert.equal(calls.length, 0);
    const id="11111111-1111-4111-8111-111111111111";
    await route.GET(new Request(`http://localhost/api/local-workflows?run_id=${id}`));
    assert.equal(new URL(calls.at(-1).url).pathname, `/api/workflows/${id}`);
    await route.GET(new Request("http://localhost/api/local-workflows?action=metrics"));
    assert.equal(new URL(calls.at(-1).url).pathname, "/api/workflows/metrics");
    await route.GET(new Request(`http://localhost/api/local-workflows?action=evaluation&run_id=${id}`));
    assert.equal(new URL(calls.at(-1).url).pathname, `/api/workflows/${id}/evaluation`);
    const beforeDiscovery=calls.length;
    assert.equal((await route.GET(new Request("http://localhost/api/local-workflows?action=ci-jobs"))).status,400);
    assert.equal(calls.length,beforeDiscovery);
    await route.GET(new Request("http://localhost/api/local-workflows?action=ci-jobs&pr_url=https%3A%2F%2Fgithub.com%2Fo%2Fr%2Fpull%2F1"));
    assert.equal(new URL(calls.at(-1).url).pathname,"/api/workflows/ci-jobs");
    assert.equal(new URL(calls.at(-1).url).searchParams.get("pr_url"),"https://github.com/o/r/pull/1");
    const post = body => route.POST(new Request("http://localhost/api/local-workflows", {method:"POST",headers:{"Content-Type":"application/json"},body:JSON.stringify(body)}));
    const before=calls.length;
    assert.equal((await post({pr_url:"https://github.com/o/r/pull/1"})).status,400);
    assert.equal(calls.length,before);
    const body={pr_url:"https://github.com/o/r/pull/1",job_url:"https://github.com/o/r/actions/runs/2/job/3"};
    const response=await post(body);
    assert.deepEqual(await response.json(),{status:"partial"});
    assert.deepEqual(JSON.parse(calls.at(-1).init.body),body);
    await post({...body,issue_url:" https://github.com/o/r/issues/4 "});
    assert.deepEqual(JSON.parse(calls.at(-1).init.body),{...body,issue_url:"https://github.com/o/r/issues/4"});
    const withIssueCalls=calls.length;
    assert.equal((await post({...body,issue_url:123})).status,400);
    assert.equal(calls.length,withIssueCalls);
    assert.equal(new URL(calls.at(-1).url).pathname,"/api/workflows");
    console.log("Workflow proxy checks passed: validation, detail, metrics, evaluation, paired inputs, Result unwrap.");
  } finally { global.fetch=originalFetch; }
}

async function main() {
  await checkRoute({ file: "src/app/api/local-ci/route.ts", endpoint: "/api/ci/diagnoses",
    key: "job_url", idKey: "diagnosis_id", sample: "https://github.com/o/r/actions/runs/1/job/2" });
  await checkRoute({ file: "src/app/api/local-issues/route.ts", endpoint: "/api/issues/triages",
    key: "issue_url", idKey: "triage_id", sample: "https://github.com/o/r/issues/12" });
  await checkKnowledge();
  await checkWorkflow();
  await checkRepoCode();
}

async function checkRepoCode() {
  const backend = loadTs("src/server/java-backend.ts");
  const route = loadTs("src/app/api/local-repo-code/route.ts", { "@/server/java-backend": backend });
  const originalFetch = global.fetch;
  const calls = [];
  global.fetch = async (url, init) => {
    calls.push({ url, init });
    return Response.json({ success: true, data: { commit_sha: "a".repeat(40), entries: [] } });
  };
  try {
    const base = "repo_url=https%3A%2F%2Fgithub.com%2Fdemo%2Frepo";
    assert.equal((await route.GET(new Request(`http://localhost/api/local-repo-code?mode=file&${base}`))).status, 400);
    assert.equal(calls.length, 0);
    const listing = await route.GET(new Request(`http://localhost/api/local-repo-code?${base}&path=src`));
    assert.equal((await listing.json()).commit_sha, "a".repeat(40));
    assert.equal(new URL(calls.at(-1).url).pathname, "/api/repo-code/entries");
    assert.equal(new URL(calls.at(-1).url).searchParams.get("path"), "src");
    const file = new URLSearchParams({ mode: "file", repo_url: "https://github.com/demo/repo",
      path: "src/App.java", commit_sha: "a".repeat(40), start_line: "121" });
    await route.GET(new Request(`http://localhost/api/local-repo-code?${file}`));
    assert.equal(new URL(calls.at(-1).url).pathname, "/api/repo-code/file");
    assert.equal(new URL(calls.at(-1).url).searchParams.get("start_line"), "121");
    console.log("Repo code proxy checks passed: pinned SHA, path and Result unwrap.");
  } finally { global.fetch = originalFetch; }
}
main().catch((error) => { console.error(error); process.exitCode = 1; });
