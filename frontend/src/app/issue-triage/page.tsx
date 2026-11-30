"use client";

import Link from "next/link";
import { useEffect, useState } from "react";

type Decision = {
  value: string; explanation: string;
  references: { evidence_id: string; evidence_quote: string }[];
};
type Report = {
  triage_id: string; created_at: string; duration_ms: number; report_saved: boolean;
  warnings: string[]; triage_status: string; model_calls: number;
  evidence: {
    source_url: string; fetched_at: string; issue_updated_at: string | null;
    issue_number: number; title: string | null; state: string | null; status: string;
    body_truncated: boolean; labels: string[]; assignees: string[];
    sources: { id: string; kind: string; text: string }[]; limitations: string[];
  };
  analysis: null | {
    summary: string; category: Decision; priority: Decision; complexity: Decision;
    action_items: string[]; missing_information: string[];
  };
};
type History = { total: number; limit: number; offset: number; items: Report[] };
const PAGE_SIZE = 5;
const labels: Record<string, string> = {
  bug: "缺陷", feature: "功能需求", question: "使用咨询", documentation: "文档",
  maintenance: "维护", unknown: "信息不足，待确认", small: "较小", medium: "中等", large: "较大",
  P0: "P0 · 紧急", P1: "P1 · 高", P2: "P2 · 常规", P3: "P3 · 较低",
};
async function readJson<T>(response: Response): Promise<T> {
  const body = await response.json() as T & { detail?: unknown };
  if (!response.ok) throw new Error(typeof body.detail === "string" ? body.detail : "请求失败，请稍后重试。");
  return body;
}

function DecisionCard({ title, decision }: { title: string; decision: Decision }) {
  return <article className="space-y-3 rounded-xl border bg-white p-5">
    <p className="text-sm text-slate-500">{title}</p>
    <h3 className="text-lg font-semibold text-indigo-700">{labels[decision.value] ?? decision.value}</h3>
    <p className="whitespace-pre-wrap break-words text-sm">{decision.explanation}</p>
    {decision.references.map((reference, index) => <div key={index} className="space-y-1">
      <p className="text-xs text-slate-500">依据 {reference.evidence_id}</p>
      <blockquote className="whitespace-pre-wrap break-words rounded-lg bg-slate-50 p-3 text-sm">{reference.evidence_quote}</blockquote>
    </div>)}
  </article>;
}

export default function IssueTriagePage() {
  const [url, setUrl] = useState("");
  const [filter, setFilter] = useState("");
  const [appliedFilter, setAppliedFilter] = useState("");
  const [report, setReport] = useState<Report | null>(null);
  const [history, setHistory] = useState<History | null>(null);
  const [busy, setBusy] = useState(false);
  const [historyBusy, setHistoryBusy] = useState(true);
  const [error, setError] = useState("");
  const [historyError, setHistoryError] = useState("");
  const disabled = busy || historyBusy;

  async function loadHistory(offset: number, issueUrl: string, signal?: AbortSignal) {
    const query = new URLSearchParams({ limit: String(PAGE_SIZE), offset: String(offset) });
    if (issueUrl.trim()) query.set("issue_url", issueUrl.trim());
    const response = await fetch(`/api/local-issues?${query}`, { cache: "no-store", signal });
    const data = await readJson<History>(response);
    if (!signal?.aborted) {
      setHistory(data); setAppliedFilter(issueUrl.trim()); setHistoryError("");
    }
  }
  useEffect(() => {
    const controller = new AbortController();
    void loadHistory(0, "", controller.signal)
      .catch(() => { if (!controller.signal.aborted) setHistoryError("历史加载失败，请检查后端后刷新历史。"); })
      .finally(() => { if (!controller.signal.aborted) setHistoryBusy(false); });
    return () => controller.abort();
  }, []);

  async function browse(offset: number, issueUrl = appliedFilter) {
    setHistoryBusy(true);
    try { await loadHistory(offset, issueUrl); }
    catch (cause) { setHistoryError(cause instanceof Error ? cause.message : "历史读取失败。"); }
    finally { setHistoryBusy(false); }
  }
  async function submit() {
    setBusy(true); setError(""); setReport(null);
    try {
      const response = await fetch("/api/local-issues", {
        method: "POST", headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ issue_url: url.trim() }),
      });
      const result = await readJson<Report>(response);
      setReport(result);
      // 报告已生成时，历史列表的失败只能单独提示，不能重新发起模型分析。
      if (result.report_saved) {
        setFilter("");
        try { await loadHistory(0, ""); }
        catch { setHistoryError("报告已保存，但列表刷新失败；点击刷新历史即可，不必重新生成。"); }
      }
    } catch (cause) { setError(cause instanceof Error ? cause.message : "分诊失败。"); }
    finally { setBusy(false); }
  }
  async function openReport(id: string) {
    setBusy(true); setError(""); setReport(null);
    try {
      const response = await fetch(`/api/local-issues?triage_id=${encodeURIComponent(id)}`, { cache: "no-store" });
      setReport(await readJson<Report>(response));
    } catch (cause) { setError(cause instanceof Error ? cause.message : "详情读取失败。"); }
    finally { setBusy(false); }
  }
  function download() {
    if (!report) return;
    const objectUrl = URL.createObjectURL(new Blob([JSON.stringify(report, null, 2)], { type: "application/json;charset=utf-8" }));
    const anchor = document.createElement("a");
    anchor.href = objectUrl; anchor.download = `issue-triage-${report.triage_id}.json`; anchor.click();
    setTimeout(() => URL.revokeObjectURL(objectUrl), 1000);
  }

  return <main className="min-h-screen bg-slate-50 p-6 text-slate-900 md:p-10">
    <div className="mx-auto max-w-6xl space-y-6">
      <nav className="flex flex-wrap gap-5 text-sm text-indigo-600">
        <Link href="/agent-lab">← 执行工作台</Link><Link href="/pr-review">PR 审查</Link><Link href="/ci-debug">CI 诊断</Link>
      </nav>
      <header className="space-y-2">
        <p className="text-sm font-semibold text-indigo-600">MY GIT FLOW · ISSUE TRIAGE</p>
        <h1 className="text-3xl font-bold">Issue 智能分诊</h1>
        <p className="text-sm text-slate-600">把问题描述整理成有证据的分类建议、优先级、工作量判断和下一步行动。</p>
      </header>
      <form onSubmit={(event) => { event.preventDefault(); void submit(); }} className="space-y-3 rounded-2xl border bg-white p-6">
        <label htmlFor="issue-url" className="block font-medium">GitHub Issue 链接</label>
        <input id="issue-url" type="url" required maxLength={1000} disabled={disabled} value={url}
          onChange={(event) => setUrl(event.target.value)} placeholder="https://github.com/用户名/仓库/issues/编号"
          className="w-full rounded-lg border p-3" />
        <button disabled={disabled || !url.trim()} className="rounded-lg bg-indigo-600 px-5 py-2 text-white disabled:opacity-50">{busy ? "正在处理…" : "生成新分诊"}</button>
        <p className="text-xs text-slate-500">生成时有可用证据才调用模型，最多两次；查看历史不调用模型。不会修改 GitHub。</p>
      </form>
      {error && <p role="alert" className="rounded-xl bg-red-50 p-4 text-red-700">{error}</p>}
      <section aria-busy={historyBusy} className="space-y-4 rounded-2xl border bg-white p-6">
        <div className="flex items-center justify-between gap-3">
          <h2 className="text-xl font-semibold">分诊历史</h2>
          <button disabled={disabled} onClick={() => void browse(0)} className="rounded-lg border px-3 py-2 text-sm disabled:opacity-50">{historyBusy ? "正在读取…" : "刷新历史"}</button>
        </div>
        <form className="flex flex-wrap gap-2" onSubmit={(event) => { event.preventDefault(); void browse(0, filter); }}>
          <label htmlFor="issue-filter" className="sr-only">按 Issue 链接筛选</label>
          <input id="issue-filter" type="url" maxLength={1000} disabled={disabled} value={filter} onChange={(event) => setFilter(event.target.value)}
            placeholder="按 Issue 链接筛选，留空查看全部" className="min-w-0 flex-1 rounded-lg border p-2 text-sm" />
          <button disabled={disabled} className="rounded-lg border px-3 py-2 text-sm disabled:opacity-50">筛选</button>
          <button type="button" disabled={disabled} onClick={() => { setFilter(""); void browse(0, ""); }} className="rounded-lg border px-3 py-2 text-sm disabled:opacity-50">全部</button>
        </form>
        <p className="break-all text-xs text-slate-500">{appliedFilter ? `当前筛选：${appliedFilter}` : "当前显示全部 Issue"}。同一 Issue 的不同分诊独立保存。</p>
        {historyError && <p role="alert" className="text-sm text-amber-700">{historyError}</p>}
        {history?.items.length === 0 && <p className="text-sm text-slate-500">暂无符合条件的已保存报告。</p>}
        {history?.items.map((item) => <button key={item.triage_id} disabled={disabled} onClick={() => void openReport(item.triage_id)}
          className="block w-full space-y-1 rounded-xl border p-4 text-left hover:border-indigo-300 disabled:opacity-50">
          <span className="block font-medium">#{item.evidence.issue_number} · {item.evidence.title || "Issue 信息不可用"}</span>
          <span className="block text-xs text-slate-500">{new Date(item.created_at).toLocaleString()} · {item.triage_status === "analyzed" ? "已分诊，待复核" : "证据不足"}
            {item.analysis ? ` · ${labels[item.analysis.category.value] ?? item.analysis.category.value}` : ""}</span>
          <span className="block break-all text-xs text-slate-500">{item.evidence.source_url}</span>
        </button>)}
        {history && <div className="flex gap-4 text-sm">
          <button disabled={disabled || history.offset === 0} onClick={() => void browse(Math.max(0, history.offset - PAGE_SIZE))}>上一页</button>
          <span>共 {history.total} 条</span>
          <button disabled={disabled || history.offset + PAGE_SIZE >= history.total} onClick={() => void browse(history.offset + PAGE_SIZE)}>下一页</button>
        </div>}
      </section>
      {report && <>
        <section className="space-y-3 rounded-2xl border bg-white p-6">
          <div className="flex flex-wrap items-center justify-between gap-3">
            <h2 className="text-xl font-semibold">分诊报告 · #{report.evidence.issue_number}</h2>
            <button type="button" onClick={download} className="rounded-lg border px-3 py-2 text-sm">下载 JSON</button>
          </div>
          <p className={report.report_saved ? "text-sm text-emerald-700" : "text-sm text-amber-700"}>{report.report_saved ? "报告已保存" : "报告未保存，请下载留存"}</p>
          {report.warnings.map((warning, index) => <p key={index} className="text-sm text-amber-700">{warning}</p>)}
          <h3 className="text-lg font-medium">{report.evidence.title || "未取得标题"}</h3>
          <p className="whitespace-pre-wrap break-words">{report.analysis?.summary ?? "没有取得足够的可引用文本，未调用模型分诊。请检查来源信息和证据限制。"}</p>
          <p className="text-sm">GitHub 状态：{report.evidence.state || "未知"} · 模型 {report.model_calls} 次 · 分析耗时 {(report.duration_ms / 1000).toFixed(1)} 秒</p>
          <p className="text-sm">已有标签：{report.evidence.labels.join("、") || "无"} · 已有负责人：{report.evidence.assignees.join("、") || "未分配或未取得"}</p>
          <p className="break-all text-xs text-slate-500">报告编号：{report.triage_id} · {new Date(report.created_at).toLocaleString()}</p>
          <p className="text-xs text-slate-500">Issue 更新时间：{report.evidence.issue_updated_at || "未取得"}</p>
          <p className="break-all text-sm">来源：{report.evidence.source_url}</p>
        </section>
        {report.analysis && <>
          <div className="grid gap-4 lg:grid-cols-3">
            <DecisionCard title="问题分类建议" decision={report.analysis.category} />
            <DecisionCard title="优先级建议" decision={report.analysis.priority} />
            <DecisionCard title="复杂度估计" decision={report.analysis.complexity} />
          </div>
          <div className="grid gap-4 md:grid-cols-2">
            <section className="space-y-3 rounded-2xl border bg-white p-6">
              <h2 className="font-semibold">建议行动项</h2>
              <ol className="list-decimal space-y-2 pl-5 text-sm">{report.analysis.action_items.map((item, index) => <li key={index}>{item}</li>)}</ol>
              {report.analysis.action_items.length === 0 && <p className="text-sm text-slate-500">暂无具体行动项。</p>}
            </section>
            <section className="space-y-3 rounded-2xl border bg-white p-6">
              <h2 className="font-semibold">仍需补充的信息</h2>
              <ul className="list-disc space-y-2 pl-5 text-sm">{report.analysis.missing_information.map((item, index) => <li key={index}>{item}</li>)}</ul>
              {report.analysis.missing_information.length === 0 && <p className="text-sm text-slate-500">模型未列出补充问题，仍需人工复核。</p>}
            </section>
          </div>
        </>}
        <section className="space-y-4 rounded-2xl border bg-white p-6">
          <h2 className="font-semibold">本次采集的证据</h2>
          {report.evidence.sources.length === 0 && <p className="text-sm text-slate-500">没有可引用片段。</p>}
          {report.evidence.sources.map((source) => <div key={source.id} className="space-y-2">
            <p className="text-xs text-slate-500">{source.id} · {source.kind === "title" ? "标题" : "正文"}</p>
            <pre className="overflow-x-auto whitespace-pre-wrap break-words rounded-lg bg-slate-900 p-4 text-sm text-slate-100">{source.text}</pre>
          </div>)}
        </section>
        <section className="space-y-3 rounded-2xl border border-amber-200 bg-amber-50 p-6">
          <h2 className="font-semibold">分析范围与限制</h2>
          <ul className="list-disc space-y-2 pl-5 text-sm">{report.evidence.limitations.map((item, index) => <li key={index}>{item}</li>)}</ul>
          <p className="text-sm">引用校验只能确认原文存在，不能证明模型建议正确；unknown 表示需要补充证据。</p>
        </section>
      </>}
    </div>
  </main>;
}
