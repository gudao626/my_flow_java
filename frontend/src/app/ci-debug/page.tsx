"use client";

import Link from "next/link";
import { useEffect, useState } from "react";

type Diagnosis = {
  diagnosis_id: string; created_at: string; duration_ms: number;
  report_saved: boolean; warnings: string[];
  diagnosis_status: string; summary: string; model_calls: number;
  hypotheses: { cause: string; evidence_id: string; evidence_quote: string; suggestion: string }[];
  evidence: {
    source_url: string; head_sha: string | null; job_name: string | null;
    status: string | null; conclusion: string | null;
    log_status: string; limitations: string[]; excerpts: { id: string; start_line: number; text: string }[];
  };
};
type HistoryPage = { total: number; limit: number; offset: number; items: Diagnosis[] };
const PAGE_SIZE = 5;
const statusLabels: Record<string, string> = {
  analyzed: "已生成待验证原因", insufficient_evidence: "证据不足", not_failed: "未进入失败诊断",
};

async function readJson<T>(response: Response): Promise<T> {
  const body = await response.json() as T & { detail?: unknown };
  if (!response.ok) throw new Error(typeof body.detail === "string" ? body.detail : "请求失败，请稍后重试。");
  return body;
}

export default function CiDebugPage() {
  const [url, setUrl] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [result, setResult] = useState<Diagnosis | null>(null);
  const [history, setHistory] = useState<HistoryPage | null>(null);
  const [historyBusy, setHistoryBusy] = useState(true);
  const [historyError, setHistoryError] = useState("");
  const [filter, setFilter] = useState("");
  const [appliedFilter, setAppliedFilter] = useState("");
  const disabled = busy || historyBusy;

  async function loadHistory(offset: number, jobUrl: string, signal?: AbortSignal) {
    const query = new URLSearchParams({ limit: String(PAGE_SIZE), offset: String(offset) });
    if (jobUrl.trim()) query.set("job_url", jobUrl.trim());
    const response = await fetch(`/api/local-ci?${query}`, { cache: "no-store", signal });
    const data = await readJson<HistoryPage>(response);
    if (!signal?.aborted) {
      setHistory(data); setAppliedFilter(jobUrl.trim()); setHistoryError("");
    }
  }

  useEffect(() => {
    const controller = new AbortController();
    void loadHistory(0, "", controller.signal)
      .catch(() => {
        if (!controller.signal.aborted) setHistoryError("诊断历史加载失败，请检查后端后刷新历史。");
      })
      .finally(() => { if (!controller.signal.aborted) setHistoryBusy(false); });
    return () => controller.abort();
  }, []);

  async function browse(offset: number, jobUrl = appliedFilter) {
    setHistoryBusy(true);
    try { await loadHistory(offset, jobUrl); }
    catch (cause) { setHistoryError(cause instanceof Error ? cause.message : "历史读取失败。"); }
    finally { setHistoryBusy(false); }
  }

  async function submit() {
    setBusy(true); setError(""); setResult(null);
    try {
      const response = await fetch("/api/local-ci", {
        method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ job_url: url.trim() }),
      });
      const report = await readJson<Diagnosis>(response);
      setResult(report);
      // 刷新历史失败不能抹掉报告，也不能重试 POST 造成重复模型费用。
      if (report.report_saved) {
        setFilter("");
        try { await loadHistory(0, ""); }
        catch { setHistoryError("报告已保存，但列表刷新失败；点击刷新历史即可，不必重新诊断。"); }
      }
    } catch (cause) { setError(cause instanceof Error ? cause.message : "请求失败。"); }
    finally { setBusy(false); }
  }

  async function openReport(id: string) {
    setBusy(true); setError(""); setResult(null);
    try {
      const response = await fetch(`/api/local-ci?diagnosis_id=${encodeURIComponent(id)}`, { cache: "no-store" });
      setResult(await readJson<Diagnosis>(response));
    } catch (cause) { setError(cause instanceof Error ? cause.message : "诊断详情读取失败。"); }
    finally { setBusy(false); }
  }

  function download() {
    if (!result) return;
    const objectUrl = URL.createObjectURL(new Blob([JSON.stringify(result, null, 2)], {
      type: "application/json;charset=utf-8",
    }));
    const anchor = document.createElement("a");
    anchor.href = objectUrl; anchor.download = `ci-diagnosis-${result.diagnosis_id}.json`;
    anchor.click(); setTimeout(() => URL.revokeObjectURL(objectUrl), 1000);
  }

  return <main className="min-h-screen bg-slate-50 p-6 text-slate-900 md:p-10">
    <div className="mx-auto max-w-5xl space-y-6">
      <Link href="/agent-lab" className="text-sm text-indigo-600">← 执行工作台</Link>
      <header><p className="text-sm font-semibold text-indigo-600">MY GIT FLOW · CI DEBUG</p>
        <h1 className="mt-2 text-3xl font-bold">CI 失败日志诊断</h1>
        <p className="mt-2 text-sm text-slate-600">从失败日志提取证据，保留分析报告，追溯每一次排障。</p>
      </header>
      <form className="space-y-3 rounded-2xl border bg-white p-6" onSubmit={(event) => { event.preventDefault(); void submit(); }}>
        <label htmlFor="job" className="block font-medium">GitHub Actions Job 链接</label>
        <input id="job" type="url" required maxLength={1000} disabled={disabled} value={url}
          onChange={(event) => setUrl(event.target.value)} className="w-full rounded-lg border p-3"
          placeholder="https://github.com/用户名/仓库/actions/runs/运行编号/job/任务编号" />
        <p className="text-sm text-slate-500">GitHub → Actions → 打开一次运行 → 点击左侧失败任务 → 复制地址。</p>
        <button disabled={disabled || !url.trim()} className="rounded-lg bg-indigo-600 px-5 py-2 text-white disabled:opacity-50">{busy ? "正在处理…" : "生成新诊断"}</button>
        <p className="text-xs text-slate-500">生成诊断有可用日志时最多调用模型两次；查看历史不调用模型。报告不会执行修复。</p>
      </form>
      {error && <p role="alert" className="rounded-lg bg-red-50 p-4 text-red-700">{error}</p>}
      <section aria-busy={historyBusy} className="space-y-4 rounded-2xl border bg-white p-6">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <h2 className="text-xl font-semibold">诊断历史</h2>
          <button disabled={disabled} onClick={() => void browse(0)} className="rounded-lg border px-3 py-2 text-sm disabled:opacity-50">{historyBusy ? "正在读取…" : "刷新历史"}</button>
        </div>
        <form className="flex flex-wrap gap-2" onSubmit={(event) => { event.preventDefault(); void browse(0, filter); }}>
          <label htmlFor="history-job" className="sr-only">按 Job 链接筛选历史</label>
          <input id="history-job" type="url" maxLength={1000} disabled={disabled} value={filter}
            onChange={(event) => setFilter(event.target.value)} placeholder="填写 Job 链接筛选，留空查看全部"
            className="min-w-0 flex-1 rounded-lg border p-2 text-sm" />
          <button disabled={disabled} className="rounded-lg border px-3 py-2 text-sm disabled:opacity-50">筛选</button>
          <button type="button" disabled={disabled} onClick={() => { setFilter(""); void browse(0, ""); }}
            className="rounded-lg border px-3 py-2 text-sm disabled:opacity-50">全部</button>
        </form>
        <p className="break-all text-xs text-slate-500">{appliedFilter ? `当前筛选：${appliedFilter}` : "当前显示全部 Job"}。历史记录代表当时采集的证据，不代表当前状态。</p>
        {historyError && <p role="alert" className="text-sm text-amber-700">{historyError}</p>}
        {history?.items.length === 0 && <p className="text-sm text-slate-500">暂无符合条件的已保存报告。</p>}
        {history?.items.map((item) => <button key={item.diagnosis_id} disabled={disabled}
          onClick={() => void openReport(item.diagnosis_id)}
          className="block w-full space-y-1 rounded-xl border p-4 text-left hover:border-indigo-300 disabled:opacity-50">
          <span className="block font-medium">{item.evidence.job_name || "Job 信息不可用"} · {statusLabels[item.diagnosis_status] ?? item.diagnosis_status}</span>
          <span className="block break-all text-xs text-slate-500">{item.evidence.source_url}</span>
          <span className="block text-xs text-slate-500">{new Date(item.created_at).toLocaleString()} · SHA {item.evidence.head_sha?.slice(0, 8) || "未取得"} · {item.hypotheses.length} 条假设</span>
        </button>)}
        {history && <div className="flex items-center gap-4 text-sm">
          <button disabled={disabled || history.offset === 0} onClick={() => void browse(Math.max(0, history.offset - PAGE_SIZE))}>上一页</button>
          <span>共 {history.total} 条 · 第 {Math.floor(history.offset / PAGE_SIZE) + 1} 页</span>
          <button disabled={disabled || history.offset + PAGE_SIZE >= history.total} onClick={() => void browse(history.offset + PAGE_SIZE)}>下一页</button>
        </div>}
      </section>
      {result && <>
        <section className="space-y-3 rounded-2xl border bg-white p-6">
          <div className="flex flex-wrap items-center justify-between gap-3">
            <h2 className="text-xl font-semibold">诊断概况</h2>
            <button type="button" onClick={download} className="rounded-lg border px-3 py-2 text-sm">下载 JSON 报告</button>
          </div>
          <p className={`text-sm ${result.report_saved ? "text-emerald-700" : "text-amber-700"}`}>{result.report_saved ? "报告已保存，可从历史重新打开" : "报告未保存，请下载留存"}</p>
          {result.warnings.map((warning, index) => <p key={index} className="text-sm text-amber-700">{warning}</p>)}
          <p className="whitespace-pre-wrap">{result.summary}</p>
          <p className="text-sm">诊断：{statusLabels[result.diagnosis_status] ?? result.diagnosis_status} · 模型 {result.model_calls} 次 · 日志 {result.evidence.log_status}</p>
          <p className="text-sm">任务：{result.evidence.job_name || "未取得"} · {result.evidence.status || "未知"} / {result.evidence.conclusion || "未知"}</p>
          <p className="text-xs text-slate-500">{new Date(result.created_at).toLocaleString()} · 分析耗时 {(result.duration_ms / 1000).toFixed(1)} 秒</p>
          <div className="space-y-1 break-all rounded-lg bg-slate-50 p-3 font-mono text-xs">
            <p>诊断编号：{result.diagnosis_id}</p><p>SHA：{result.evidence.head_sha || "未取得"}</p>
          </div>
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
          {result.evidence.excerpts.length === 0 && <p className="text-sm text-slate-500">本次未取得可用日志片段。</p>}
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
