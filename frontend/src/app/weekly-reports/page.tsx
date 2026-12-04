"use client";

import Link from "next/link";
import { useEffect, useState } from "react";

type Source = { id: string; kind: string; url: string; created_at: string; excerpt: string };
type Point = { text: string; source_ids: string[] };
type Report = { report_id: string; repo_url: string; week_start: string; week_end: string;
  created_at: string; status: string; report_saved: boolean; knowledge_document_id?: string | null;
  summary: string; model_calls: number; sources: Source[]; highlights: Point[]; risks: Point[];
  next_actions: Point[]; warnings: string[]; limitations: string[] };
type Page = { total: number; limit: number; offset: number; items: Report[] };
type Schedule = { enabled: boolean; cron: string; zone: string; target_week_start: string; repos: string[];
  recent_runs: { repo_url: string; week_start: string; status: string; report_id?: string | null; started_at: string; finished_at?: string | null }[] };
const button = "rounded-lg border px-4 py-2 text-sm hover:bg-indigo-50 disabled:opacity-40";

function mondayUtc() {
  const now = new Date();
  const day = now.getUTCDay();
  now.setUTCDate(now.getUTCDate() - ((day + 6) % 7));
  return now.toISOString().slice(0, 10);
}
async function read<T>(url: string, init?: RequestInit): Promise<T> {
  const response = await fetch(url, { ...init, cache: "no-store" });
  const body = await response.json() as T & { detail?: unknown };
  if (!response.ok) throw new Error(typeof body.detail === "string" ? body.detail : `请求失败 (${response.status})`);
  return body;
}
function Points({ title, items }: { title: string; items: Point[] }) {
  return <section className="space-y-2"><h3 className="font-semibold">{title}</h3>
    {items.length === 0 ? <p className="text-sm text-slate-500">本次无有来源的条目。</p> :
      <ul className="list-disc space-y-2 pl-5 text-sm">{items.map((item, index) =>
        <li key={index}>{item.text}<span className="ml-2 font-mono text-xs text-indigo-700">[{item.source_ids.join(", ")}]</span></li>)}</ul>}
  </section>;
}
export default function WeeklyReportsPage() {
  const [repo, setRepo] = useState(""); const [week, setWeek] = useState(mondayUtc);
  const [report, setReport] = useState<Report | null>(null); const [page, setPage] = useState<Page | null>(null);
  const [busy, setBusy] = useState(true); const [error, setError] = useState("");
  const [approvalKey, setApprovalKey] = useState("");
  const [schedule, setSchedule] = useState<Schedule | null>(null);
  const [historyError, setHistoryError] = useState("");
  useEffect(() => {
    const controller = new AbortController();
    void read<Page>("/api/local-weekly-reports?limit=5&offset=0", { signal: controller.signal })
      .then(data => { if (!controller.signal.aborted) setPage(data); })
      .catch(() => { if (!controller.signal.aborted) setHistoryError("历史读取失败，请检查后端。 "); })
      .finally(() => { if (!controller.signal.aborted) setBusy(false); });
    void read<Schedule>("/api/local-weekly-reports?action=schedule", { signal: controller.signal })
      .then(data => { if (!controller.signal.aborted) setSchedule(data); })
      .catch(() => { /* 调度状态不可用时，手动生成仍可继续。 */ });
    return () => controller.abort();
  }, []);
  async function act(action: () => Promise<void>) {
    setBusy(true); setError("");
    try { await action(); } catch (cause) { setError(cause instanceof Error ? cause.message : "请求失败。"); }
    finally { setBusy(false); }
  }
  async function history(offset: number) {
    setPage(await read<Page>(`/api/local-weekly-reports?limit=5&offset=${offset}`));
    setHistoryError("");
  }
  function download() {
    if (!report) return;
    const url = URL.createObjectURL(new Blob([JSON.stringify(report, null, 2)], { type: "application/json;charset=utf-8" }));
    const link = document.createElement("a"); link.href = url; link.download = `weekly-report-${report.report_id}.json`; link.click();
    setTimeout(() => URL.revokeObjectURL(url), 1000);
  }
  return <main className="min-h-screen bg-slate-50 px-5 py-10 text-slate-900"><div className="mx-auto max-w-5xl space-y-6">
    <nav className="flex gap-4 text-sm text-indigo-700"><Link href="/agent-lab">← 执行工作台</Link><Link href="/knowledge">知识库</Link></nav>
    <header><h1 className="text-3xl font-bold">研发周报与沉淀</h1><p className="mt-2 text-sm text-slate-600">按 UTC 周汇总本地已保存的研发报告。定时任务只生成待审核草稿，写入知识库仍需人工确认。</p></header>
    <form className="space-y-3 rounded-2xl border bg-white p-6" onSubmit={event => { event.preventDefault(); void act(async () => {
      const data = await read<Report>("/api/local-weekly-reports", { method: "POST", headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ repo_url: repo.trim(), week_start: week }) });
      setReport(data);
      if (data.report_saved) try { await history(0); } catch { setHistoryError("周报已保存，历史刷新失败；无需重新生成。"); }
    }); }}>
      <label className="block text-sm font-medium">GitHub 仓库主页</label><input required value={repo} onChange={event => setRepo(event.target.value)} placeholder="https://github.com/owner/repo" className="w-full rounded-lg border p-3" />
      <label className="block text-sm font-medium">周一日期（UTC）</label><input required type="date" value={week} onChange={event => setWeek(event.target.value)} className="rounded-lg border p-3" />
      <div><button disabled={busy} className={button}>生成周报</button></div>
    </form>
    <section className="space-y-3 rounded-2xl border bg-white p-6"><h2 className="text-lg font-semibold">后台定时生成</h2>
      {!schedule ? <p className="text-sm text-slate-500">调度状态尚未加载。手动生成不受影响。</p> : <>
        <p className="text-sm">{schedule.enabled ? `已启用：${schedule.repos.length} 个仓库` : "未启用：在根目录 .env 配置 WEEKLY_REPORT_REPOS 后重启后端。"}</p>
        <p className="text-xs text-slate-500">计划：{schedule.cron}（{schedule.zone}）· 当前目标为上一完整 UTC 周：{schedule.target_week_start}。重启后不会自动补齐更早周次。</p>
        {schedule.repos.map(item => <p key={item} className="break-all font-mono text-xs text-indigo-700">{item}</p>)}
        {schedule.enabled && <div className="flex flex-wrap items-center gap-3"><input type="password" autoComplete="off" value={approvalKey} onChange={event => setApprovalKey(event.target.value)} placeholder="人工确认密钥" className="rounded-lg border p-2 text-sm" />
          <button disabled={busy || !approvalKey} className={button} onClick={() => {
            if (!window.confirm("立即处理上一个完整 UTC 周？可能调用模型并产生费用；同仓库同周只处理一次。")) return;
            void act(async () => { setSchedule(await read<Schedule>("/api/local-weekly-reports?action=trigger", { method: "POST", headers: { "X-Action-Approval-Key": approvalKey } })); setApprovalKey(""); try { await history(0); } catch { setHistoryError("调度已执行，但历史刷新失败。"); } });
          }}>立即处理上周</button></div>}
        {schedule.recent_runs.map(item => <p key={`${item.repo_url}:${item.week_start}`} className="break-all text-xs text-slate-600">{item.week_start} · {item.repo_url} · {item.status}{item.report_id ? ` · ${item.report_id}` : ""}</p>)}
        <p className="text-xs text-slate-500">started 长时间不结束或 failed/save_failed 时不会自动重试，请先人工检查日志和已有报告，避免重复计费。</p>
      </>}
    </section>
    {error && <p role="alert" className="rounded-lg bg-red-50 p-3 text-sm text-red-700">{error}</p>}
    <div className="grid gap-6 lg:grid-cols-[1fr_2fr]"><section className="space-y-3 rounded-2xl border bg-white p-6">
      <h2 className="text-lg font-semibold">历史周报</h2>{historyError && <p className="text-sm text-amber-700">{historyError}</p>}
      {page?.items.map(item => <button key={item.report_id} disabled={busy} className="block w-full rounded-lg border p-3 text-left text-sm hover:bg-indigo-50" onClick={() => void act(async () => setReport(await read<Report>(`/api/local-weekly-reports?report_id=${item.report_id}`)))}>
        <span className="block break-all">{item.repo_url}</span><span className="text-slate-500">{item.week_start} · {item.status}</span></button>)}
      {page?.items.length === 0 && <p className="text-sm text-slate-500">暂无周报。</p>}
      {page && <div className="flex items-center gap-3 text-sm"><button disabled={busy || page.offset === 0} onClick={() => void act(() => history(Math.max(0, page.offset - 5)))}>上一页</button><span>共 {page.total} 条</span><button disabled={busy || page.offset + page.limit >= page.total} onClick={() => void act(() => history(page.offset + 5))}>下一页</button></div>}
    </section><section className="space-y-5 rounded-2xl border bg-white p-6">
      <h2 className="text-lg font-semibold">周报详情</h2>{!report ? <p className="text-sm text-slate-500">生成或选择一份周报。</p> : <>
        <p className="break-all text-sm">{report.repo_url} · {report.week_start} 至 {report.week_end}（结束日期不包含）</p>
        <p className="text-xs text-slate-500">{report.status} · {report.sources.length} 条历史来源 · 模型调用 {report.model_calls} 次 · {report.report_saved ? "已保存" : "未保存"}</p>
        {report.warnings.map((item, i) => <p key={i} className="text-sm text-amber-700">{item}</p>)}
        <p className="whitespace-pre-wrap text-sm">{report.summary}</p>
        <Points title="进展" items={report.highlights} /><Points title="风险" items={report.risks} /><Points title="下一步" items={report.next_actions} />
        <div className="flex flex-wrap gap-3"><button className={button} onClick={download}>下载 JSON</button>
          {report.status === "draft" && report.report_saved && <button disabled={busy} className={button} onClick={() => {
            if (!window.confirm("已核对内容与来源？确认后将这份周报写入本地知识库。")) return;
            void act(async () => { const updated = await read<Report>(`/api/local-weekly-reports?action=publish&report_id=${report.report_id}`, { method: "POST", headers: { "X-Action-Approval-Key": approvalKey } }); setReport(updated); setApprovalKey(""); try { await history(0); } catch { setHistoryError("已写入知识库，但历史刷新失败。"); } });
          }}>确认并写入知识库</button>}</div>
        {report.status === "draft" && report.report_saved && <label className="block text-sm">人工确认密钥（只在点击发布时发送）<input type="password" autoComplete="off" value={approvalKey} onChange={event => setApprovalKey(event.target.value)} className="mt-1 w-full rounded-lg border p-2" /></label>}
        {report.knowledge_document_id && <p className="text-sm text-indigo-700">知识文档：{report.knowledge_document_id}</p>}
        <details><summary className="cursor-pointer text-sm font-medium">查看来源与限制</summary><div className="mt-3 space-y-2">{report.sources.map(source => <div key={source.id} className="rounded-lg border p-3 text-xs"><p className="font-mono">{source.id} · {source.created_at}</p><a href={source.url} target="_blank" rel="noreferrer" className="break-all text-indigo-700">{source.url}</a><p className="mt-1 whitespace-pre-wrap">{source.excerpt}</p></div>)}{report.limitations.map((item, i) => <p key={i} className="text-xs text-slate-500">{item}</p>)}</div></details>
      </>}
    </section></div>
  </div></main>;
}
