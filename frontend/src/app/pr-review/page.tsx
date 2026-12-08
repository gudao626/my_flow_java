"use client";

import Link from "next/link";
import { useEffect, useState } from "react";

type Finding = {
  severity: "high" | "medium" | "low"; filename: string; title: string;
  explanation: string; evidence: string; suggestion: string;
};
type CodeReference = { filename: string; source_url: string; start_line: number; end_line: number };
type Report = {
  review_id: string; created_at: string; report_saved: boolean; warnings: string[];
  source_url: string; head_sha: string; base_sha: string; ci_assessment: string;
  code_context_status?: string; code_references?: CodeReference[];
  summary: string; findings: Finding[]; limitations: string[]; merge_readiness: "not_assessed";
};
const severityLabels = { high: "优先检查", medium: "重点关注", low: "改进建议" };
const ciLabels: Record<string, string> = {
  observed_success: "本次读取的检查均成功", failed: "观察到失败检查",
  pending: "检查尚未完成", insufficient_evidence: "检查证据不足",
};

export default function ReviewPage() {
  const [url, setUrl] = useState("");
  const [report, setReport] = useState<Report | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [history, setHistory] = useState<{ total: number; offset: number; items: Report[] } | null>(null);
  const [historyError, setHistoryError] = useState("");

  async function loadHistory(offset = 0, signal?: AbortSignal) {
    const response = await fetch(`/api/local-review?limit=5&offset=${offset}`, { signal, cache: "no-store" });
    if (!response.ok) throw new Error("审查历史读取失败，可刷新重试。");
    const data = await response.json() as { total: number; offset: number; items: Report[] };
    if (!signal?.aborted) { setHistory(data); setHistoryError(""); }
  }
  useEffect(() => {
    const controller = new AbortController();
    void loadHistory(0, controller.signal).catch(() => {
      if (!controller.signal.aborted) setHistoryError("历史加载失败，请点击刷新。");
    });
    return () => controller.abort();
  }, []);

  async function browse(offset: number) {
    setBusy(true);
    try { await loadHistory(offset); }
    catch { setHistoryError("历史刷新失败，请重试；不需要重新生成报告。"); }
    finally { setBusy(false); }
  }

  async function submit() {
    // 新请求先清空旧报告，避免失败后把旧报告误认为本次结果。
    setReport(null); setError(""); setBusy(true);
    try {
      const response = await fetch("/api/local-review", {
        method: "POST", headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ pr_url: url.trim() }),
      });
      const data = await response.json() as Report & { detail?: unknown };
      if (!response.ok) {
        if (response.status === 409) throw new Error("查询期间 PR 发生更新，请重新审查。");
        if (response.status === 422) throw new Error("PR 链接格式错误，请填写 https://github.com/用户名/仓库/pull/编号。");
        throw new Error(typeof data.detail === "string" ? data.detail : `审查失败 (${response.status})`);
      }
      setReport(data);
      if (data.report_saved) {
        try { await loadHistory(); }
        catch { setHistoryError("报告已保存，但列表刷新失败，可手动刷新。"); }
      }
    } catch (cause) { setError(cause instanceof Error ? cause.message : "审查失败，请稍后重试。"); }
    finally { setBusy(false); }
  }

  function download() {
    if (!report) return;
    // 只导出当前报告，不把环境配置或密钥包含在下载文件中。
    const blob = new Blob([JSON.stringify(report, null, 2)], { type: "application/json;charset=utf-8" });
    const objectUrl = URL.createObjectURL(blob);
    const anchor = document.createElement("a");
    anchor.href = objectUrl; anchor.download = `pr-review-${report.head_sha.slice(0, 8)}.json`;
    anchor.click(); setTimeout(() => URL.revokeObjectURL(objectUrl), 1000);
  }

  return <main className="min-h-screen bg-slate-50 p-6 text-slate-900 md:p-10">
    <div className="mx-auto max-w-5xl space-y-6">
      <header className="space-y-2">
        <Link href="/agent-lab" className="text-sm text-indigo-600">← 执行工作台</Link>
        <p className="text-sm font-semibold text-indigo-600">MY GIT FLOW · CODE REVIEW</p>
        <h1 className="text-3xl font-bold">PR 代码审查</h1>
        <p className="text-sm text-slate-600">基于代码差异和 CI 证据生成待核验问题；结论仍需人工复核。</p>
      </header>
      <form className="space-y-3 rounded-2xl border bg-white p-6" onSubmit={(event) => { event.preventDefault(); void submit(); }}>
        <label htmlFor="pr-url" className="block font-medium">GitHub PR 链接</label>
        <input id="pr-url" type="url" required maxLength={1000} value={url} disabled={busy}
          placeholder="https://github.com/gudao626/my_flow/pull/2" className="w-full rounded-lg border p-3"
          onChange={(event) => setUrl(event.target.value)} />
        <button disabled={busy || !url.trim()} className="rounded-lg bg-indigo-600 px-5 py-2 text-white disabled:opacity-50">
          {busy ? "正在收集证据并审查…" : "开始审查"}
        </button>
        <p className="text-xs text-slate-500">生成报告会调用模型；查看历史不会。历史报告代表当时版本，不代表 PR 当前状态。</p>
      </form>
      {error && <p role="alert" className="rounded-xl bg-red-50 p-4 text-red-700">{error}</p>}
      <section className="space-y-3 rounded-2xl border bg-white p-6">
        <h2 className="text-xl font-semibold">审查历史</h2>
        {historyError && <p role="alert" className="text-amber-700">{historyError}</p>}
        <button disabled={busy} onClick={() => void browse(0)} className="rounded border px-3 py-2">刷新历史</button>
        {history?.items.length === 0 && <p>暂无已保存报告。</p>}
        {history?.items.map((item) => <button key={item.review_id} disabled={busy} className="block w-full rounded border p-3 text-left"
          onClick={async () => {
            setBusy(true); setError(""); setReport(null);
            try {
              const response = await fetch(`/api/local-review?review_id=${item.review_id}`, { cache: "no-store" });
              if (!response.ok) throw new Error("报告详情读取失败。");
              setReport(await response.json() as Report);
            } catch { setError("报告详情读取失败，请重试。"); }
            finally { setBusy(false); }
          }}>
          <span className="block break-all text-sm">{item.source_url}</span>
          <span className="text-xs text-slate-500">{new Date(item.created_at).toLocaleString()} · {item.head_sha.slice(0, 8)} · {item.findings.length} 个待核验问题</span>
        </button>)}
        {history && <div className="flex gap-4">
          <button disabled={busy || history.offset === 0} onClick={() => void browse(Math.max(0, history.offset - 5))}>上一页</button>
          <span>共 {history.total} 条</span>
          <button disabled={busy || history.offset + 5 >= history.total} onClick={() => void browse(history.offset + 5)}>下一页</button>
        </div>}
      </section>
      {report && <>
        <section className="space-y-3 rounded-2xl border bg-white p-6">
          <div className="flex flex-wrap items-center justify-between gap-3">
            <h2 className="text-xl font-semibold">审查概况</h2>
            <button type="button" onClick={download} className="rounded-lg border px-3 py-2 text-sm">下载 JSON 报告</button>
          </div>
          <p className="text-sm">{report.report_saved ? "报告已保存" : "报告未保存，请下载留存"} · {new Date(report.created_at).toLocaleString()}</p>
          {report.warnings.map((warning, index) => <p key={index} className="text-amber-700">{warning}</p>)}
          {/* 不渲染模型生成的 HTML，防止报告内容被当作页面脚本执行。 */}
          <p className="whitespace-pre-wrap break-words">{report.summary}</p>
          <p className="text-sm">CI：{ciLabels[report.ci_assessment] ?? report.ci_assessment}</p>
          <p className="text-sm">合并条件：未评估</p>
          <div className="break-all rounded-lg bg-slate-50 p-3 font-mono text-xs">
            <p>来源提交 head：{report.head_sha}</p><p>目标提交 base：{report.base_sha}</p>
          </div>
          <p className="break-all text-sm">来源：{report.source_url}</p>
        </section>
        <section className="space-y-3 rounded-2xl border bg-white p-6">
          <h2 className="text-xl font-semibold">改动文件的周边代码</h2>
          <p className="text-sm text-slate-600">读取状态：{report.code_context_status ?? "旧报告未记录"}。链接固定到 PR head 提交；问题证据仍以本次 patch 原文为准。</p>
          {(report.code_references ?? []).length === 0 && <p className="text-sm text-slate-500">本次没有可展示的周边代码链接。</p>}
          {(report.code_references ?? []).map(item => <a key={item.source_url} href={item.source_url}
            target="_blank" rel="noopener noreferrer" className="block break-all text-sm text-indigo-700">
            {item.filename} · 第 {item.start_line}～{item.end_line} 行 ↗
          </a>)}
        </section>
        <section className="space-y-4">
          <h2 className="text-xl font-semibold">待人工核验的问题 · {report.findings.length}</h2>
          {report.findings.length === 0 && <p className="rounded-xl border bg-white p-5">在提供的证据中未识别到问题，不代表代码安全或可以合并。</p>}
          {report.findings.map((finding, index) => <article key={index} className="space-y-3 rounded-2xl border bg-white p-6">
            <span className="rounded bg-amber-50 px-2 py-1 text-xs text-amber-800">{severityLabels[finding.severity]}</span>
            <h3 className="text-lg font-semibold">{index + 1}. {finding.title}</h3>
            <p className="break-all font-mono text-xs text-slate-500">{finding.filename}</p>
            <p className="whitespace-pre-wrap break-words">{finding.explanation}</p>
            <p className="text-sm font-semibold">代码证据</p>
            <pre className="overflow-x-auto rounded-lg bg-slate-900 p-4 text-sm text-slate-100"><code>{finding.evidence}</code></pre>
            <p className="text-sm font-semibold">处理建议</p><p className="whitespace-pre-wrap break-words">{finding.suggestion}</p>
          </article>)}
        </section>
        <section className="rounded-2xl border border-amber-200 bg-amber-50 p-6">
          <h2 className="font-semibold">本次审查范围与限制</h2>
          <ul className="mt-3 list-disc space-y-2 pl-5 text-sm">{report.limitations.map((item, index) => <li key={index}>{item}</li>)}</ul>
          <p className="mt-3 text-sm">引用校验仅确认片段存在，不证明模型推断正确；请到 GitHub 结合上下文复核。</p>
        </section>
      </>}
    </div>
  </main>;
}
