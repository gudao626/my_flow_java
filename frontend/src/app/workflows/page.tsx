"use client";
import Link from "next/link";
import { useEffect, useState } from "react";
type Run = {
  run_id: string; created_at: string; pr_url: string; job_url: string; issue_url?: string | null; status: string;
  version_assessment: string; summary: string; model_calls: number; duration_ms: number;
  report_saved: boolean; warnings: string[]; plan: string[]; planned_nodes?: string[]; planner_mode?: string;
  planner_warnings?: string[]; attention_items: string[]; limitations: string[];
  steps: { node: string; status: string; duration_ms: number; error_code: number | null; error_kind?: string | null; message: string }[];
  review: null | { head_sha: string; summary: string; findings: { title: string; filename: string; evidence: string; suggestion: string }[] };
  issue?: null | { triage_status: string; report_saved: boolean; evidence: { title: string; state: string; source_url: string; status: string }; analysis: null | { summary: string; category: { value: string }; priority: { value: string }; complexity: { value: string }; action_items: string[]; missing_information: string[] } };
  ci: null | { summary: string; diagnosis_status: string; evidence: { head_sha: string | null }; hypotheses: { cause: string; evidence_quote: string; suggestion: string }[] };
  ci_evidence: null | { head_sha: string | null; log_status: string };
};
type History = { total: number; offset: number; items: Run[] };
type Evaluation = { run_id: string; evaluated_at: string; overall_status: string; status_reason: string; model_calls: number; duration_ms: number; checks: { name: string; status: string; detail: string; value: number }[]; limitations: string[] };
type Metrics = { total_runs: number; sampled_runs: number; ready_runs: number; partial_runs: number; evidence_mismatch_runs: number; attention_runs: number; average_duration_ms: number; average_model_calls: number; stage_failure_rate: number; latest_run_at?: string; status_breakdown: { status: string; count: number }[]; limitations: string[] };
type JobDiscovery = { pr_url: string; head_sha: string; status: string; limitations: string[]; jobs: { job_url: string; run_id: string; job_id: string; name: string; status: string; conclusion: string }[] };
const names: Record<string,string> = { planner: "规则 Planner", issue_agent: "Issue 分诊节点", pr_agent: "PR 分析节点", ci_agent: "CI 分析节点", observer: "规则 Observer" };
const labels: Record<string,string> = { partial: "部分结果", evidence_mismatch: "版本不一致", needs_attention: "有待确认事项", ready_for_human_review: "证据已整理，待人工复核" };
async function requestJson<T>(path: string, init?: RequestInit): Promise<T> {
  const response = await fetch(path, { ...init, cache: "no-store" });
  const body = await response.json() as T & { detail?: unknown };
  if (!response.ok) throw new Error(typeof body.detail === "string" ? body.detail : "请求失败。");
  return body;
}
export default function WorkflowPage() {
  const [pr, setPr] = useState(""); const [job, setJob] = useState(""); const [issue, setIssue] = useState("");
  const [busy, setBusy] = useState(true); const [error, setError] = useState("");
  const [historyError, setHistoryError] = useState("");
  const [report, setReport] = useState<Run | null>(null); const [history, setHistory] = useState<History | null>(null);
  const [evaluation, setEvaluation] = useState<Evaluation | null>(null);
  const [metrics, setMetrics] = useState<Metrics | null>(null);
  const [candidates, setCandidates] = useState<JobDiscovery | null>(null);
  useEffect(() => {
    const controller = new AbortController();
    void Promise.all([requestJson<History>("/api/local-workflows?limit=5&offset=0", { signal: controller.signal }), requestJson<Metrics>("/api/local-workflows?action=metrics", { signal: controller.signal })])
      .then(([historyData, metricsData]) => { if (!controller.signal.aborted) { setHistory(historyData); setMetrics(metricsData); } })
      .catch(() => { if (!controller.signal.aborted) setHistoryError("历史加载失败，请确认后端已重启。"); })
      .finally(() => { if (!controller.signal.aborted) setBusy(false); });
    return () => controller.abort();
  }, []);
  async function perform(action: () => Promise<void>) {
    setBusy(true); setError("");
    try { await action(); } catch (cause) { setError(cause instanceof Error ? cause.message : "请求失败。"); }
    finally { setBusy(false); }
  }
  async function loadHistory(offset: number) {
    setHistory(await requestJson<History>(`/api/local-workflows?limit=5&offset=${offset}`)); setHistoryError("");
  }
  async function loadMetrics() { setMetrics(await requestJson<Metrics>("/api/local-workflows?action=metrics")); }
  function download() {
    if (!report) return;
    const url = URL.createObjectURL(new Blob([JSON.stringify(report,null,2)],{type:"application/json;charset=utf-8"}));
    const anchor = document.createElement("a"); anchor.href=url; anchor.download=`workflow-${report.run_id}.json`; anchor.click();
    setTimeout(()=>URL.revokeObjectURL(url),1000);
  }
  return <main className="min-h-screen bg-slate-50 p-6 text-slate-900 md:p-10"><div className="mx-auto max-w-6xl space-y-6">
    <nav className="flex flex-wrap gap-5 text-sm text-indigo-600"><Link href="/agent-lab">← 执行工作台</Link><Link href="/pr-review">PR 审查</Link><Link href="/ci-debug">CI 诊断</Link></nav>
    <header className="space-y-2"><p className="text-sm font-semibold text-indigo-600">MY GIT FLOW · COLLABORATION GRAPH</p><h1 className="text-3xl font-bold">Issue × PR × CI 协作分析</h1><p className="text-sm text-slate-600">受约束 Planner 选择路线，规则 Observer 汇总证据缺口。</p></header>
    <form className="space-y-3 rounded-2xl border bg-white p-6" onSubmit={event=>{event.preventDefault();void perform(async()=>{
      setReport(null);setEvaluation(null);const data=await requestJson<Run>("/api/local-workflows",{method:"POST",headers:{"Content-Type":"application/json"},body:JSON.stringify({pr_url:pr.trim(),job_url:job.trim(),...(issue.trim()?{issue_url:issue.trim()}:{})})});
      setReport(data);if(data.report_saved)try{await loadHistory(0);}catch{setHistoryError("结果已保存，但列表刷新失败；刷新历史即可，不必重跑。");}
    });}}>
      <label className="block text-sm" htmlFor="workflow-issue">相关 Issue 链接（可选，由你指定）</label><input id="workflow-issue" type="url" maxLength={1000} disabled={busy} value={issue} onChange={e=>setIssue(e.target.value)} className="w-full rounded-lg border p-3" placeholder="https://github.com/用户名/仓库/issues/编号" />
      <p className="text-xs text-slate-500">必须与 PR 同仓库；填写链接不代表系统已证明该 Issue 与 PR 有关联。</p>
      <label className="block text-sm" htmlFor="workflow-pr">GitHub PR 链接</label><input id="workflow-pr" type="url" required maxLength={1000} disabled={busy} value={pr} onChange={e=>{setPr(e.target.value);setCandidates(null);}} className="w-full rounded-lg border p-3" placeholder="https://github.com/用户名/仓库/pull/编号" />
      <button type="button" disabled={busy || !pr.trim()} onClick={()=>void perform(async()=>{setCandidates(null);setCandidates(await requestJson<JobDiscovery>(`/api/local-workflows?action=ci-jobs&pr_url=${encodeURIComponent(pr.trim())}`));})} className="rounded-lg border border-indigo-300 px-4 py-2 text-sm text-indigo-700 disabled:opacity-50">查询同提交 Job 候选</button>
      {candidates&&<section className="space-y-3 rounded-lg border border-indigo-100 bg-indigo-50 p-4"><p className="text-sm font-medium">发现状态：{candidates.status} · PR head {candidates.head_sha}</p><p className="text-xs text-slate-600">这是有限的 Actions 候选列表。请选择一个 Job，再运行协作图；查询候选不调用模型。</p>{candidates.jobs.length===0&&<p className="text-sm text-amber-700">未找到同 PR head SHA 的 Job。若 GitHub 使用合成提交运行 CI，可从 GitHub 复制 Job 链接到独立 CI 诊断页；当前协作图会跳过与 PR head SHA 不同的 Job。</p>}{candidates.jobs.map(item=><div key={item.job_url} className="flex flex-wrap items-center justify-between gap-2 rounded border bg-white p-3 text-sm"><div className="min-w-0"><p className="break-all font-medium">{item.name || "未命名 Job"}</p><p className="text-slate-600">{item.status} · {item.conclusion || "未完成"} · Run {item.run_id}</p></div><button type="button" disabled={busy} onClick={()=>setJob(item.job_url)} className="rounded bg-indigo-600 px-3 py-2 text-white disabled:opacity-50">选择此 Job</button></div>)}<ul className="list-disc pl-5 text-xs text-slate-600">{candidates.limitations.map((item,i)=><li key={i}>{item}</li>)}</ul></section>}
      <label className="block text-sm" htmlFor="workflow-job">同仓库具体 Job 链接</label><input id="workflow-job" type="url" required maxLength={1000} disabled={busy} value={job} onChange={e=>setJob(e.target.value)} className="w-full rounded-lg border p-3" placeholder="https://github.com/用户名/仓库/actions/runs/编号/job/编号" />
      <button disabled={busy || !pr.trim() || !job.trim()} className="rounded-lg bg-indigo-600 px-5 py-2 text-white disabled:opacity-50">{busy?"正在处理…":"运行协作图"}</button>
      <p className="text-xs text-slate-500">可能调用模型：选填 Issue 最多两次，PR 最多两次，CI 最多两次。先核对 SHA，再决定是否执行 CI 模型。结果返回后显示阶段记录，当前不提供实时流式进度。</p>
    </form>
    {error&&<p role="alert" className="rounded-lg bg-red-50 p-4 text-red-700">{error}</p>}
    {metrics&&<section className="space-y-3 rounded-2xl border bg-white p-6"><div className="flex flex-wrap items-center justify-between gap-2"><h2 className="text-xl font-semibold">运行指标</h2><button disabled={busy} onClick={()=>void perform(loadMetrics)} className="text-sm text-indigo-600">刷新指标</button></div><div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-5"><article className="rounded-xl bg-indigo-50 p-3"><p className="text-xs text-slate-500">总运行次数</p><p className="text-2xl font-bold">{metrics.total_runs}</p><p className="text-xs text-slate-500">采样 {metrics.sampled_runs} 条</p></article><article className="rounded-xl bg-emerald-50 p-3"><p className="text-xs text-slate-500">待人工复核</p><p className="text-2xl font-bold">{metrics.ready_runs}</p></article><article className="rounded-xl bg-amber-50 p-3"><p className="text-xs text-slate-500">有待确认</p><p className="text-2xl font-bold">{metrics.attention_runs}</p></article><article className="rounded-xl bg-slate-100 p-3"><p className="text-xs text-slate-500">平均耗时</p><p className="text-2xl font-bold">{(metrics.average_duration_ms/1000).toFixed(1)}s</p></article><article className="rounded-xl bg-red-50 p-3"><p className="text-xs text-slate-500">阶段失败率</p><p className="text-2xl font-bold">{(metrics.stage_failure_rate*100).toFixed(1)}%</p></article></div><p className="text-xs text-slate-500">仅统计最近 100 条工作流快照；指标用于执行治理，不代表模型正确率或合并许可。</p></section>}
    <section className="space-y-3 rounded-2xl border bg-white p-6"><div className="flex justify-between"><h2 className="text-xl font-semibold">工作流历史</h2><button disabled={busy} onClick={()=>void perform(async()=>{await loadHistory(0);await loadMetrics();})} className="text-sm text-indigo-600">刷新历史</button></div>
      {historyError&&<p role="alert" className="text-sm text-amber-700">{historyError}</p>}{history?.items.length===0&&<p className="text-sm text-slate-500">暂无记录。</p>}
      {history?.items.map(item=><button key={item.run_id} disabled={busy} className="block w-full space-y-1 rounded-xl border p-3 text-left" onClick={()=>void perform(async()=>{setReport(null);setEvaluation(null);setReport(await requestJson<Run>(`/api/local-workflows?run_id=${item.run_id}`));})}><span className="block break-all text-sm">{item.pr_url}</span><span className="text-xs text-slate-500">{new Date(item.created_at).toLocaleString()} · {labels[item.status]??item.status}</span></button>)}
      {history&&<div className="flex gap-4 text-sm"><button disabled={busy||history.offset===0} onClick={()=>void perform(()=>loadHistory(Math.max(0,history.offset-5)))}>上一页</button><span>共 {history.total} 条</span><button disabled={busy||history.offset+5>=history.total} onClick={()=>void perform(()=>loadHistory(history.offset+5))}>下一页</button></div>}
    </section>
    {report&&<>
      <section className="space-y-3 rounded-2xl border bg-white p-6"><div className="flex flex-wrap justify-between gap-3"><h2 className="text-xl font-semibold">{labels[report.status]??report.status}</h2><div className="flex gap-2"><button onClick={()=>void perform(async()=>setEvaluation(await requestJson<Evaluation>(`/api/local-workflows?action=evaluation&run_id=${report.run_id}`)))} className="rounded border border-indigo-300 px-3 py-2 text-sm text-indigo-700">规则评估</button><button onClick={download} className="rounded border px-3 py-2 text-sm">下载 JSON</button></div></div><p>{report.summary}</p><p className="text-sm">{report.report_saved?"工作流已保存":"工作流未保存，请下载留存"} · 已返回报告中的模型调用 {report.model_calls} 次 · {(report.duration_ms/1000).toFixed(1)} 秒</p>{report.warnings.map((x,i)=><p key={i} className="text-sm text-amber-700">{x}</p>)}<p className="break-all font-mono text-xs">{report.run_id}</p><p className="text-sm">Planner 模式：{report.planner_mode ?? "旧记录未记录"} · 节点：{(report.planned_nodes ?? []).join(" → ")}</p>{(report.planner_warnings ?? []).map((x,i)=><p key={i} className="text-sm text-amber-700">{x}</p>)}<ol className="list-decimal space-y-1 pl-5 text-sm">{report.plan.map((x,i)=><li key={i}>{x}</li>)}</ol></section>
      {evaluation&&<section className="space-y-3 rounded-2xl border border-indigo-200 bg-indigo-50 p-6"><div className="flex flex-wrap justify-between gap-2"><h2 className="font-semibold">规则评估：{evaluation.overall_status}</h2><span className="text-xs text-slate-600">{new Date(evaluation.evaluated_at).toLocaleString()}</span></div><p className="text-sm">{evaluation.status_reason}</p><div className="grid gap-2 md:grid-cols-2">{evaluation.checks.map(check=><article key={check.name} className="rounded border bg-white p-3"><p className="font-medium">{check.name} · {check.status}</p><p className="text-sm text-slate-600">{check.detail}</p><p className="font-mono text-xs">value={check.value}</p></article>)}</div><p className="text-xs text-slate-600">这是对已保存快照的确定性审计，不会再次调用模型、GitHub 或协作图。</p></section>}
      <section className="grid gap-3 md:grid-cols-5">{report.steps.map((s,i)=><article key={i} className="space-y-2 rounded-xl border bg-white p-4"><h3 className="font-medium">{names[s.node]??s.node}</h3><p className={s.status==="completed"?"text-sm text-emerald-700":"text-sm text-amber-700"}>{s.status}{s.error_code?` · HTTP ${s.error_code}`:""}</p>{s.error_kind&&<p className="break-all rounded bg-amber-50 px-2 py-1 font-mono text-xs text-amber-800">{s.error_kind}</p>}<p className="text-xs text-slate-600">{s.message}</p><p className="text-xs text-slate-500">{s.duration_ms.toFixed(0)} ms</p></article>)}</section>
      <section className="space-y-3 rounded-2xl border border-amber-200 bg-amber-50 p-6"><h2 className="font-semibold">Observer · 待确认事项</h2><p className="text-sm">版本关系：{report.version_assessment} · 合并条件：未评估</p><p className="break-all font-mono text-xs">PR head：{report.review?.head_sha??"未取得"}<br/>Job head：{report.ci?.evidence.head_sha??report.ci_evidence?.head_sha??"未取得"}</p><ul className="list-disc space-y-2 pl-5 text-sm">{report.attention_items.map((x,i)=><li key={i}>{x}</li>)}</ul></section>
      {report.issue&&<section className="space-y-3 rounded-2xl border bg-white p-6"><h2 className="text-xl font-semibold">Issue 节点输出</h2><p className="break-all text-sm">{report.issue.evidence.source_url}</p><p className="text-sm">{report.issue.evidence.title} · {report.issue.evidence.state} · {report.issue.triage_status}</p><p className="text-sm">{report.issue.analysis?.summary??"证据不足，未生成分析。"}</p>{report.issue.analysis&&<><p className="text-sm">分类：{report.issue.analysis.category.value} · 优先级：{report.issue.analysis.priority.value} · 复杂度：{report.issue.analysis.complexity.value}</p><h3 className="font-medium">建议行动</h3><ul className="list-disc space-y-1 pl-5 text-sm">{report.issue.analysis.action_items.map((x,i)=><li key={i}>{x}</li>)}</ul><h3 className="font-medium">待补信息</h3><ul className="list-disc space-y-1 pl-5 text-sm">{report.issue.analysis.missing_information.map((x,i)=><li key={i}>{x}</li>)}</ul></>}</section>}
      {report.review&&<section className="space-y-3 rounded-2xl border bg-white p-6"><h2 className="text-xl font-semibold">PR 节点输出</h2><p className="whitespace-pre-wrap">{report.review.summary}</p>{report.review.findings.map((f,i)=><article key={i} className="space-y-2 rounded border p-3"><h3 className="font-medium">{f.title}</h3><p className="break-all text-xs">{f.filename}</p><pre className="overflow-auto rounded bg-slate-900 p-3 text-sm text-white">{f.evidence}</pre><p className="text-sm">{f.suggestion}</p></article>)}</section>}
      {report.ci&&<section className="space-y-3 rounded-2xl border bg-white p-6"><h2 className="text-xl font-semibold">CI 节点输出</h2><p className="whitespace-pre-wrap">{report.ci.summary}</p>{report.ci.hypotheses.map((h,i)=><article key={i} className="space-y-2 rounded border p-3"><h3 className="font-medium">{h.cause}</h3><pre className="overflow-auto rounded bg-slate-900 p-3 text-sm text-white">{h.evidence_quote}</pre><p className="text-sm">{h.suggestion}</p></article>)}</section>}
      <section className="rounded-2xl border bg-white p-6"><h2 className="font-semibold">工作流边界</h2><ul className="mt-3 list-disc space-y-2 pl-5 text-sm">{report.limitations.map((x,i)=><li key={i}>{x}</li>)}</ul></section>
    </>}
  </div></main>;
}
