"use client";

import Link from "next/link";
import { useState } from "react";

type Diagnosis = {
  diagnosis_status: string; summary: string; model_calls: number;
  hypotheses: { cause: string; evidence_id: string; evidence_quote: string; suggestion: string }[];
  evidence: {
    source_url: string; head_sha: string; job_name: string; status: string; conclusion: string;
    log_status: string; limitations: string[]; excerpts: { id: string; start_line: number; text: string }[];
  };
};

export default function CiDebugPage() {
  const [url, setUrl] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [result, setResult] = useState<Diagnosis | null>(null);

  async function submit() {
    setBusy(true); setError(""); setResult(null);
    try {
      const response = await fetch("/api/local-ci", {
        method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ job_url: url.trim() }),
      });
      const body = await response.json() as Diagnosis & { detail?: string };
      if (!response.ok) throw new Error(body.detail ?? "CI 诊断失败。");
      setResult(body);
    } catch (cause) { setError(cause instanceof Error ? cause.message : "请求失败。"); }
    finally { setBusy(false); }
  }

  return <main className="min-h-screen bg-slate-50 p-6 text-slate-900 md:p-10">
    <div className="mx-auto max-w-5xl space-y-6">
      <Link href="/agent-lab" className="text-sm text-indigo-600">← 执行工作台</Link>
      <header><p className="text-sm font-semibold text-indigo-600">MY GIT FLOW · CI DEBUG</p>
        <h1 className="mt-2 text-3xl font-bold">CI 失败日志诊断</h1>
        <p className="mt-2 text-sm text-slate-600">读取一个失败 Job 的日志片段，生成待验证原因与排查建议。</p>
      </header>
      <form className="space-y-3 rounded-2xl border bg-white p-6" onSubmit={(event) => { event.preventDefault(); void submit(); }}>
        <label htmlFor="job" className="block font-medium">GitHub Actions Job 链接</label>
        <input id="job" type="url" required maxLength={1000} disabled={busy} value={url}
          onChange={(event) => setUrl(event.target.value)} className="w-full rounded-lg border p-3"
          placeholder="https://github.com/用户名/仓库/actions/runs/运行编号/job/任务编号" />
        <p className="text-sm text-slate-500">GitHub → Actions → 打开一次运行 → 点击左侧失败任务 → 复制地址。</p>
        <button disabled={busy || !url.trim()} className="rounded-lg bg-indigo-600 px-5 py-2 text-white disabled:opacity-50">{busy ? "正在读取日志并诊断…" : "开始诊断"}</button>
        <p className="text-xs text-slate-500">有可用日志时最多调用模型两次。当前诊断不保存历史，也不会执行修复。</p>
      </form>
      {error && <p role="alert" className="rounded-lg bg-red-50 p-4 text-red-700">{error}</p>}
      {result && <>
        <section className="space-y-3 rounded-2xl border bg-white p-6">
          <h2 className="text-xl font-semibold">诊断概况</h2>
          <p className="whitespace-pre-wrap">{result.summary}</p>
          <p className="text-sm">诊断：{result.diagnosis_status} · 模型 {result.model_calls} 次 · 日志 {result.evidence.log_status}</p>
          <p className="text-sm">任务：{result.evidence.job_name} · {result.evidence.status} / {result.evidence.conclusion}</p>
          <p className="break-all font-mono text-xs">SHA：{result.evidence.head_sha}</p>
          <p className="break-all text-sm">来源：{result.evidence.source_url}</p>
        </section>
        {result.hypotheses.map((item, index) => <article key={index} className="space-y-3 rounded-2xl border bg-white p-6">
          <h2 className="font-semibold">待验证原因 {index + 1}：{item.cause}</h2>
          <p className="text-xs text-slate-500">依据片段 {item.evidence_id}</p>
          <pre className="overflow-x-auto rounded-lg bg-slate-900 p-4 text-sm text-slate-100">{item.evidence_quote}</pre>
          <p className="whitespace-pre-wrap">建议：{item.suggestion}</p>
        </article>)}
        <section className="space-y-3 rounded-2xl border bg-white p-6">
          <h2 className="font-semibold">提取的日志证据</h2>
          {result.evidence.excerpts.map((excerpt) => <div key={excerpt.id}>
            <p className="mb-2 text-xs">{excerpt.id} · 已读取日志第 {excerpt.start_line} 行起</p>
            <pre className="overflow-x-auto rounded-lg bg-slate-900 p-4 text-sm text-slate-100">{excerpt.text}</pre>
          </div>)}
        </section>
        <section className="rounded-2xl border border-amber-200 bg-amber-50 p-6">
          <h2 className="font-semibold">证据限制</h2>
          <ul className="mt-3 list-disc space-y-2 pl-5 text-sm">{result.evidence.limitations.map((item, index) => <li key={index}>{item}</li>)}</ul>
        </section>
      </>}
    </div>
  </main>;
}
