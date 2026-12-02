"use client";
import Link from "next/link";
import { useEffect, useState } from "react";

type Item = { number:number; title:string; url:string };
type Run = { id:number; name:string; status:string; conclusion:string; head_sha:string; url:string };
type Snapshot = { snapshot_id:string; repo_url:string; captured_at:string; default_branch:string; status:string;
  report_saved:boolean; issue_sample_count:number; pr_sample_count:number; run_sample_count:number;
  issues_has_more:boolean; prs_has_more:boolean; runs_has_more:boolean; summary:string;
  issues:Item[]; prs:Item[]; runs:Run[]; limitations:string[]; warnings:string[] };
type History = { total:number; offset:number; items:Snapshot[] };

async function readJson<T>(url:string, init?:RequestInit):Promise<T> {
  const response = await fetch(url,{...init,cache:"no-store"});
  const body = await response.json() as T & {detail?:unknown};
  if(!response.ok) throw new Error(typeof body.detail === "string" ? body.detail : "请求失败。");
  return body;
}

export default function RepoHealthPage() {
  const [url,setUrl] = useState(""); const [report,setReport] = useState<Snapshot|null>(null);
  const [history,setHistory] = useState<History|null>(null); const [busy,setBusy] = useState(false);
  const [error,setError] = useState(""); const [historyError,setHistoryError] = useState("");
  useEffect(()=>{const controller=new AbortController();
    void readJson<History>("/api/local-repo-health?limit=5&offset=0",{signal:controller.signal})
      .then(value=>{if(!controller.signal.aborted)setHistory(value);})
      .catch(()=>{if(!controller.signal.aborted)setHistoryError("历史加载失败，请确认后端已重启。");});
    return ()=>controller.abort();},[]);
  async function act(operation:()=>Promise<void>) {setBusy(true);setError("");try{await operation();}catch(e){setError(e instanceof Error?e.message:"请求失败。");}finally{setBusy(false);}}
  async function load(offset:number){setHistory(await readJson<History>(`/api/local-repo-health?limit=5&offset=${offset}`));setHistoryError("");}
  function download(){if(!report)return;const blob=new Blob([JSON.stringify(report,null,2)],{type:"application/json;charset=utf-8"});const objectUrl=URL.createObjectURL(blob);const a=document.createElement("a");a.href=objectUrl;a.download=`repo-health-${report.snapshot_id}.json`;a.click();setTimeout(()=>URL.revokeObjectURL(objectUrl),1000);}
  return <main className="min-h-screen bg-slate-50 p-6 text-slate-900 md:p-10"><div className="mx-auto max-w-5xl space-y-6">
    <nav className="text-sm text-indigo-600"><Link href="/agent-lab">← 执行工作台</Link></nav>
    <header><p className="text-sm font-semibold text-indigo-600">MY GIT FLOW · REPO HEALTH</p><h1 className="mt-2 text-3xl font-bold">仓库健康全景</h1><p className="mt-2 text-slate-600">采集有限的开放 Issue、PR 和默认分支 Actions 运行，保留来源与证据缺口。</p></header>
    <form className="space-y-3 rounded-2xl border bg-white p-6" onSubmit={event=>{event.preventDefault();void act(async()=>{setReport(null);const result=await readJson<Snapshot>("/api/local-repo-health",{method:"POST",headers:{"Content-Type":"application/json"},body:JSON.stringify({repo_url:url.trim()})});setReport(result);if(result.report_saved)try{await load(0);}catch{setHistoryError("快照已保存，但历史刷新失败；无需重新采集。");}});}}>
      <label htmlFor="repo-url" className="block font-medium">GitHub 仓库主页链接</label><input id="repo-url" type="url" required maxLength={1000} value={url} disabled={busy} onChange={e=>setUrl(e.target.value)} placeholder="https://github.com/gudao626/my_flow_java" className="w-full rounded-lg border p-3" />
      <button disabled={busy||!url.trim()} className="rounded-lg bg-indigo-600 px-5 py-2 text-white disabled:opacity-50">{busy?"正在采集…":"生成健康快照"}</button><p className="text-xs text-slate-500">仅调用 GitHub，不调用模型；每次点击会产生一次新快照。采样数量不是全量统计。</p>
    </form>
    {error&&<p role="alert" className="rounded bg-red-50 p-4 text-red-700">{error}</p>}
    <section className="space-y-3 rounded-2xl border bg-white p-6"><h2 className="text-xl font-semibold">历史快照</h2>{historyError&&<p className="text-sm text-amber-700">{historyError}</p>}{history?.items.length===0&&<p className="text-sm text-slate-500">暂无快照。</p>}{history?.items.map(item=><button key={item.snapshot_id} disabled={busy} onClick={()=>void act(async()=>setReport(await readJson<Snapshot>(`/api/local-repo-health?snapshot_id=${item.snapshot_id}`)))} className="block w-full rounded-lg border p-3 text-left text-sm"><span className="block font-medium">{item.repo_url}</span><span className="text-slate-500">{new Date(item.captured_at).toLocaleString()} · {item.status}</span></button>)}{history&&<div className="flex gap-4 text-sm"><button disabled={busy||history.offset===0} onClick={()=>void act(()=>load(Math.max(0,history.offset-5)))}>上一页</button><span>共 {history.total} 条</span><button disabled={busy||history.offset+5>=history.total} onClick={()=>void act(()=>load(history.offset+5))}>下一页</button></div>}</section>
    {report&&<><section className="space-y-3 rounded-2xl border bg-white p-6"><div className="flex justify-between gap-3"><h2 className="text-xl font-semibold">{report.repo_url}</h2><button onClick={download} className="rounded border px-3 py-2 text-sm">下载 JSON</button></div><p className="text-sm">默认分支：{report.default_branch} · 状态：{report.status} · {report.report_saved?"已保存":"未保存，请下载"}</p><p>{report.summary}</p>{report.warnings.map((x,i)=><p key={i} className="text-sm text-amber-700">{x}</p>)}</section>
      <div className="grid gap-4 md:grid-cols-3">{([["开放 Issue",report.issues,report.issues_has_more],["开放 PR",report.prs,report.prs_has_more]] as const).map(([label,items,more])=><section key={label} className="space-y-3 rounded-2xl border bg-white p-5"><h3 className="font-semibold">{label} · 采样 {items.length} 条{more?"（后续还有分页）":""}</h3>{items.map(x=><a key={x.url} href={x.url} target="_blank" rel="noopener noreferrer" className="block break-words text-sm text-indigo-700">#{x.number} {x.title}</a>)}</section>)}<section className="space-y-3 rounded-2xl border bg-white p-5"><h3 className="font-semibold">Actions 运行 · 采样 {report.runs.length} 条{report.runs_has_more?"（后续还有分页）":""}</h3>{report.runs.map(x=><a key={x.url} href={x.url} target="_blank" rel="noopener noreferrer" className="block text-sm text-indigo-700">{x.name||`Run ${x.id}`} · {x.status} · {x.conclusion||"未完成"}</a>)}</section></div>
      <section className="rounded-2xl border bg-white p-6"><h3 className="font-semibold">证据边界</h3><ul className="mt-2 list-disc space-y-1 pl-5 text-sm">{report.limitations.map((x,i)=><li key={i}>{x}</li>)}</ul></section></>}
  </div></main>;
}
