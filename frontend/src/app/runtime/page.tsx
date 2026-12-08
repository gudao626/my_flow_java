"use client";

import Link from "next/link";
import { useEffect, useState } from "react";

type Tool = { name: string; description: string; input_schema: unknown };
type Skill = { name: string; description: string; allowed_tools: string[]; max_calls: number; timeout_ms: number; parallel_allowed: boolean };
type RuntimeResult = { tool_name?: string; status: string; duration_ms: number; content?: unknown; error_kind?: string };
type SkillResult = { skill_name: string; status: string; execution_mode: string; duration_ms: number; results: RuntimeResult[] };

async function json<T>(url: string, init?: RequestInit): Promise<T> {
  const response = await fetch(url, { ...init, cache: "no-store" });
  const data = await response.json() as T & { detail?: unknown };
  if (!response.ok) throw new Error(typeof data.detail === "string" ? data.detail : "请求失败 (" + response.status + ")");
  return data;
}

export default function RuntimePage() {
  const [tools, setTools] = useState<Tool[]>([]);
  const [skills, setSkills] = useState<Skill[]>([]);
  const [toolName, setToolName] = useState("get_utc_time");
  const [argumentsText, setArgumentsText] = useState("{}");
  const [skillName, setSkillName] = useState("github-pr-evidence");
  const [callsText, setCallsText] = useState('[{"name":"get_github_pr","arguments":{"pr_url":"https://github.com/o/r/pull/1"}},{"name":"get_github_pr_files","arguments":{"pr_url":"https://github.com/o/r/pull/1"}}]');
  const [result, setResult] = useState<unknown>(null);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    void Promise.all([
      json<Tool[]>("/api/local-runtime?action=tools"),
      json<Skill[]>("/api/local-runtime?action=skills"),
    ]).then(([toolItems, skillItems]) => {
      setTools(toolItems); setSkills(skillItems);
    }).catch((cause) => setError(cause instanceof Error ? cause.message : "运行时清单加载失败"));
  }, []);

  async function callMcp() {
    setBusy(true); setError("");
    try {
      const args = JSON.parse(argumentsText) as unknown;
      setResult(await json<RuntimeResult>("/api/local-runtime", {
        method: "POST", headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ action: "mcp_call", name: toolName, arguments: args }),
      }));
    } catch (cause) { setError(cause instanceof Error ? cause.message : "MCP 调用失败"); }
    finally { setBusy(false); }
  }

  async function runSkill() {
    setBusy(true); setError("");
    try {
      const calls = JSON.parse(callsText) as unknown;
      setResult(await json<SkillResult>("/api/local-runtime", {
        method: "POST", headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ action: "skill_run", skill_name: skillName, calls, parallel: true }),
      }));
    } catch (cause) { setError(cause instanceof Error ? cause.message : "Skill 执行失败"); }
    finally { setBusy(false); }
  }

  return <main className="min-h-screen bg-slate-50 p-6 text-slate-900 md:p-10">
    <div className="mx-auto max-w-6xl space-y-6">
      <header>
        <Link href="/agent-lab" className="text-sm font-medium text-indigo-600">← 返回执行工作台</Link>
        <p className="mt-5 text-sm font-semibold text-indigo-600">MY GIT FLOW · RUNTIME</p>
        <h1 className="mt-2 text-3xl font-bold">MCP 工具与 Skill Runtime</h1>
        <p className="mt-2 text-sm text-slate-600">MCP 负责工具发现/调用，Skill 负责工具白名单、预算、超时和并发编排。</p>
      </header>
      {error && <p role="alert" className="rounded-xl bg-red-50 p-4 text-red-700">{error}</p>}
      <div className="grid gap-6 lg:grid-cols-2">
        <section className="space-y-4 rounded-2xl border bg-white p-6">
          <h2 className="text-lg font-semibold">MCP tools/list</h2>
          <div className="max-h-80 space-y-2 overflow-y-auto">{tools.map((tool) => <button key={tool.name} className="block w-full rounded-lg border p-3 text-left hover:bg-indigo-50" onClick={() => setToolName(tool.name)}>
            <p className="font-mono text-sm">{tool.name}</p><p className="mt-1 text-xs text-slate-600">{tool.description}</p>
          </button>)}</div>
          <h2 className="pt-2 text-lg font-semibold">MCP tools/call</h2>
          <input className="w-full rounded-lg border p-3 font-mono text-sm" value={toolName} onChange={(e) => setToolName(e.target.value)} />
          <textarea className="min-h-28 w-full rounded-lg border p-3 font-mono text-xs" value={argumentsText} onChange={(e) => setArgumentsText(e.target.value)} />
          <button className="rounded-lg bg-indigo-600 px-4 py-2 text-sm text-white disabled:opacity-40" disabled={busy} onClick={() => void callMcp()}>调用 MCP 工具</button>
        </section>
        <section className="space-y-4 rounded-2xl border bg-white p-6">
          <h2 className="text-lg font-semibold">Skill Runtime</h2>
          <div className="space-y-2">{skills.map((skill) => <button key={skill.name} className="block w-full rounded-lg border p-3 text-left hover:bg-emerald-50" onClick={() => setSkillName(skill.name)}>
            <p className="font-semibold">{skill.name}</p><p className="mt-1 text-xs text-slate-600">{skill.description}</p><p className="mt-1 text-xs text-slate-500">工具 {skill.allowed_tools.join(", ")} · 最多 {skill.max_calls} 次 · {skill.parallel_allowed ? "支持并行" : "串行"}</p>
          </button>)}</div>
          <input className="w-full rounded-lg border p-3 font-mono text-sm" value={skillName} onChange={(e) => setSkillName(e.target.value)} />
          <textarea className="min-h-36 w-full rounded-lg border p-3 font-mono text-xs" value={callsText} onChange={(e) => setCallsText(e.target.value)} />
          <button className="rounded-lg bg-emerald-600 px-4 py-2 text-sm text-white disabled:opacity-40" disabled={busy} onClick={() => void runSkill()}>并行运行 Skill</button>
        </section>
      </div>
      <section className="rounded-2xl border bg-white p-6">
        <h2 className="text-lg font-semibold">运行结果</h2>
        <pre className="mt-3 max-h-96 overflow-auto rounded-lg bg-slate-900 p-4 text-xs text-emerald-300">{result ? JSON.stringify(result, null, 2) : "选择工具或 Skill 后执行。"}</pre>
      </section>
      <p className="text-xs text-slate-500">当前 MCP 是本地 HTTP adapter，复用 ToolRegistry 的安全校验；Skill 是后端固定白名单，不允许模型动态扩大权限。跨服务 MCP transport 和分布式调度仍需后续接入。</p>
    </div>
  </main>;
}
