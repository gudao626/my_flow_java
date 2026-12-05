"use client";

import Link from "next/link";
import { useState } from "react";

type Entry = { path: string; type: string; size: number };
type Line = { number: number; text: string };
type RepoCode = { repo_url: string; commit_sha: string; path: string; kind: "directory" | "file";
  source_url: string; truncated: boolean; start_line: number; next_line: number;
  total_lines: number; entries: Entry[]; lines: Line[]; limitations: string[] };

async function requestCode(params: URLSearchParams): Promise<RepoCode> {
  const response = await fetch(`/api/local-repo-code?${params}`, { cache: "no-store" });
  const data = await response.json() as RepoCode & { detail?: string };
  if (!response.ok) throw new Error(data.detail ?? "代码读取失败，请检查仓库权限与链接。");
  return data;
}

export default function RepoCodePage() {
  const [repo, setRepo] = useState("");
  const [directory, setDirectory] = useState("");
  const [sha, setSha] = useState("");
  const [view, setView] = useState<RepoCode | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  async function run(work: () => Promise<void>) {
    setBusy(true); setError("");
    try { await work(); } catch (cause) { setError(cause instanceof Error ? cause.message : "代码读取失败。"); }
    finally { setBusy(false); }
  }
  async function list(path: string, commitSha = sha) {
    const params = new URLSearchParams({ mode: "entries", repo_url: repo.trim(), path, commit_sha: commitSha });
    const result = await requestCode(params);
    setView(result); setDirectory(path); setSha(result.commit_sha);
  }
  async function read(path: string, start = 1) {
    const params = new URLSearchParams({ mode: "file", repo_url: repo.trim(), path,
      commit_sha: sha, start_line: String(start) });
    setView(await requestCode(params));
  }

  return <main className="min-h-screen bg-slate-50 p-6 text-slate-900 md:p-10">
    <div className="mx-auto max-w-5xl space-y-6">
      <Link href="/agent-lab" className="text-sm text-indigo-600">← 执行工作台</Link>
      <header><p className="text-sm font-semibold text-indigo-600">MY GIT FLOW · CODE EVIDENCE</p>
        <h1 className="mt-2 text-3xl font-bold">仓库代码证据</h1>
        <p className="mt-2 text-slate-600">按固定提交浏览目录和文件，核对行号与 GitHub 来源。读取不调用模型，也不保存代码。</p>
      </header>
      <form className="space-y-3 rounded-2xl border bg-white p-6" onSubmit={event => {
        event.preventDefault(); void run(async () => { setSha(""); setDirectory(""); setView(null); await list("", ""); });
      }}>
        <label htmlFor="code-repo" className="block font-medium">GitHub 仓库主页链接</label>
        <input id="code-repo" type="url" required maxLength={300} value={repo} disabled={busy}
          onChange={event => { setRepo(event.target.value); setSha(""); setView(null); }}
          placeholder="https://github.com/gudao626/my_flow_java" className="w-full rounded-lg border p-3" />
        <button disabled={busy || !repo.trim()} className="rounded-lg bg-indigo-600 px-5 py-2 text-white disabled:opacity-50">
          {busy ? "正在读取…" : "读取默认分支目录"}</button>
      </form>
      {error && <p role="alert" className="rounded-lg bg-red-50 p-4 text-red-700">{error}</p>}
      {view && <section className="space-y-4 rounded-2xl border bg-white p-6">
        <div className="flex flex-wrap items-center gap-3">
          <h2 className="min-w-0 flex-1 break-all text-xl font-semibold">{view.path || "仓库根目录"}</h2>
          <a href={view.source_url} target="_blank" rel="noopener noreferrer" className="text-sm text-indigo-700">在 GitHub 核对 ↗</a>
        </div>
        <p className="break-all text-xs text-slate-500">固定提交：{view.commit_sha}</p>
        {view.kind === "directory" ? <>
          {directory && <button disabled={busy} onClick={() => void run(() => list(directory.split("/").slice(0, -1).join("/")))}
            className="rounded border px-3 py-1 text-sm">返回上级目录</button>}
          <div className="divide-y rounded-lg border">{view.entries.map(item =>
            <button key={item.path} disabled={busy || !["file", "dir"].includes(item.type)}
              onClick={() => void run(() => item.type === "dir" ? list(item.path) : read(item.path))}
              className="flex w-full justify-between gap-3 p-3 text-left text-sm hover:bg-slate-50 disabled:opacity-50">
              <span className="break-all">{item.type === "dir" ? "📁" : "📄"} {item.path}</span>
              <span className="shrink-0 text-slate-500">{item.type}{item.type === "file" ? ` · ${item.size} B` : ""}</span>
            </button>)}</div>
          {view.entries.length === 0 && <p>当前目录没有可显示条目。</p>}
        </> : <>
          <button disabled={busy} onClick={() => void run(() => list(directory))} className="rounded border px-3 py-1 text-sm">返回目录</button>
          <pre className="overflow-x-auto rounded-xl bg-slate-900 p-4 text-sm text-slate-100">{view.lines.map(line =>
            `${String(line.number).padStart(5, " ")}  ${line.text}`).join("\n")}</pre>
          <p className="text-sm text-slate-600">共 {view.total_lines} 行，当前从第 {view.start_line} 行读取。</p>
          {view.next_line > 0 && <button disabled={busy} onClick={() => void run(() => read(view.path, view.next_line))}
            className="rounded border px-3 py-1 text-sm text-indigo-700">继续读取第 {view.next_line} 行起 →</button>}
        </>}
        {view.truncated && <p className="text-sm text-amber-700">本次结果有截断，请继续读取或打开 GitHub 原文件核对。</p>}
        <ul className="list-disc space-y-1 pl-5 text-xs text-slate-500">{view.limitations.map((item, i) => <li key={i}>{item}</li>)}</ul>
      </section>}
    </div>
  </main>;
}
