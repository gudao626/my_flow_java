"use client";

import Link from "next/link";
import { useEffect, useState } from "react";

type Document = { document_id: string; title: string; repo_url: string; source_ref: string; content_hash: string;
  created_at: string; chunk_count: number; already_exists: boolean; active: boolean; content: string | null };
type Page = { total: number; offset: number; items: Document[] };
type Search = { status: string; engine: string; embedding_mode?: string; rerank_mode?: string; repo_url: string; active_versions_only: boolean; terms: string[]; limitations: string[];
  hits: { document_id: string; title: string; repo_url: string; source_ref: string; content_hash: string;
    chunk_index: number; start_line: number; end_line: number; content: string; rank: number; vector_score?: number; rrf_score?: number; rerank_score?: number; citation_id: string }[] };

async function requestJson<T>(path: string, init?: RequestInit): Promise<T> {
  const response = await fetch(path, { ...init, cache: "no-store" });
  const body = await response.json() as T & { detail?: unknown };
  if (!response.ok) throw new Error(typeof body.detail === "string" ? body.detail : "请求失败。");
  return body;
}

export default function KnowledgePage() {
  const [title, setTitle] = useState("");
  const [repoUrl, setRepoUrl] = useState("");
  const [source, setSource] = useState("");
  const [content, setContent] = useState("");
  const [query, setQuery] = useState("");
  const [busy, setBusy] = useState(true);
  const [error, setError] = useState("");
  const [listError, setListError] = useState("");
  const [message, setMessage] = useState("");
  const [page, setPage] = useState<Page | null>(null);
  const [selected, setSelected] = useState<Document | null>(null);
  const [results, setResults] = useState<Search | null>(null);

  useEffect(() => {
    const controller = new AbortController();
    void requestJson<Page>("/api/local-knowledge?limit=5&offset=0", { signal: controller.signal })
      .then((data) => { if (!controller.signal.aborted) setPage(data); })
      .catch(() => { if (!controller.signal.aborted) setListError("文档列表加载失败，请确认已重启后端后刷新列表。"); })
      .finally(() => { if (!controller.signal.aborted) setBusy(false); });
    return () => controller.abort();
  }, []);

  async function perform(action: () => Promise<void>) {
    setBusy(true); setError("");
    try { await action(); }
    catch (cause) { setError(cause instanceof Error ? cause.message : "操作失败。"); }
    finally { setBusy(false); }
  }
  async function loadPage(offset: number) {
    setPage(await requestJson<Page>(`/api/local-knowledge?limit=5&offset=${offset}`));
    setListError("");
  }
  async function importDocument() {
    setMessage("");
    const data = await requestJson<Document>("/api/local-knowledge", {
      method: "POST", headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ title, repo_url: repoUrl, source_ref: source, content }),
    });
    setSelected(data); setResults(null);
    setMessage(data.already_exists
      ? `相同文档已存在，已复用原记录；${data.active ? "它是当前版本" : "它是历史版本，如需使用请单独设为当前"}。`
      : `导入成功，已建立 ${data.chunk_count} 个片段，并设为该来源的当前版本。`);
    // 导入成功后列表刷新失败应独立提示，不能把已提交的数据说成导入失败。
    try { await loadPage(0); }
    catch { setListError("文档已保存，但列表刷新失败；刷新列表即可，不必重新导入。"); }
  }

  async function activateVersion(id: string) {
    const data = await requestJson<Document>("/api/local-knowledge?action=activate", {
      method: "POST", headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ document_id: id }),
    });
    setSelected(data); setResults(null);
    setMessage(`已将“${data.title}”设为来源 ${data.source_ref} 的当前版本。请重新检索；之前的聊天回答不会自动更新。`);
    try { await loadPage(page?.offset ?? 0); }
    catch { setListError("版本已切换，但列表刷新失败，请刷新列表查看最新标记。"); }
  }

  return <main className="min-h-screen bg-slate-50 p-6 text-slate-900 md:p-10">
    <div className="mx-auto max-w-6xl space-y-6">
      <nav className="flex flex-wrap gap-5 text-sm text-indigo-600"><Link href="/agent-lab">← 执行工作台</Link><Link href="/issue-triage">Issue 分诊</Link><Link href="/pr-review">PR 审查</Link><Link href="/ci-debug">CI 诊断</Link></nav>
      <header className="space-y-2"><p className="text-sm font-semibold text-indigo-600">MY GIT FLOW · KNOWLEDGE</p>
        <h1 className="text-3xl font-bold">项目知识库</h1><p className="text-sm text-slate-600">手工导入文档，检索原文证据。聊天 Agent 可通过 search_knowledge 使用这些片段。</p></header>
      {error && <p role="alert" className="rounded-xl bg-red-50 p-4 text-red-700">{error}</p>}
      {message && <p role="status" className="rounded-xl bg-emerald-50 p-4 text-emerald-800">{message}</p>}
      <div className="grid gap-6 lg:grid-cols-2">
        <form className="space-y-3 rounded-2xl border bg-white p-6" onSubmit={(event) => { event.preventDefault(); void perform(importDocument); }}>
          <h2 className="text-xl font-semibold">导入 Markdown / TXT</h2>
          <label className="block text-sm" htmlFor="doc-file">选择 UTF-8 文本文件，或直接填写下方正文</label>
          <input id="doc-file" type="file" accept=".md,.txt" disabled={busy} className="block w-full text-sm" onChange={(event) => {
            const file = event.target.files?.[0];
            if (!file) return;
            void perform(async () => {
              if (!/\.(md|txt)$/i.test(file.name) || file.size > 180000) throw new Error("请选择不超过 180 KB 的 Markdown 或 TXT 文件。");
              const text = await file.text();
              if (text.length > 60000) throw new Error("正文最多 60000 字符。");
              setContent(text); setTitle(file.name); setSource(file.name);
            });
          }} />
          <label className="block text-sm" htmlFor="doc-title">标题</label>
          <input id="doc-title" required maxLength={200} disabled={busy} value={title} onChange={(event) => setTitle(event.target.value)} className="w-full rounded-lg border p-2" />
          <label className="block text-sm" htmlFor="doc-repo">GitHub 仓库主页（留空＝未归属资料）</label>
          <input id="doc-repo" type="url" maxLength={300} disabled={busy} value={repoUrl}
            onChange={(event) => { setRepoUrl(event.target.value); setResults(null); }}
            placeholder="https://github.com/owner/repo" className="w-full rounded-lg border p-2" />
          <label className="block text-sm" htmlFor="doc-source">来源标签，例如 docs/development.md</label>
          <input id="doc-source" required maxLength={300} disabled={busy} value={source} onChange={(event) => setSource(event.target.value)} className="w-full rounded-lg border p-2" />
          <label className="block text-sm" htmlFor="doc-content">正文 · {content.length} / 60000 字符</label>
          <textarea id="doc-content" required maxLength={60000} disabled={busy} value={content} onChange={(event) => setContent(event.target.value)} className="min-h-48 w-full rounded-lg border p-3 font-mono text-sm" />
          <button disabled={busy || !content.trim() || !title.trim() || !source.trim()} className="rounded-lg bg-indigo-600 px-4 py-2 text-white disabled:opacity-50">导入新版本并设为当前</button>
          <p className="text-xs text-slate-500">同一仓库内的同一来源标签共用当前版本。仓库链接只用于检索隔离，不会触发 URL 下载；留空的旧资料只能在未归属范围检索。</p>
        </form>
        <section className="space-y-4 rounded-2xl border bg-white p-6">
          <div className="flex justify-between gap-3"><h2 className="text-xl font-semibold">已导入文档</h2><button disabled={busy} onClick={() => void perform(() => loadPage(0))} className="text-sm text-indigo-600">刷新列表</button></div>
          {listError && <p role="alert" className="text-sm text-amber-700">{listError}</p>}
          {page?.items.length === 0 && <p className="text-sm text-slate-500">暂无文档，可以先导入 docs/knowledge-demo.md。</p>}
          {page?.items.map((item) => <div key={item.document_id} className="space-y-2 rounded-xl border p-3">
            <button disabled={busy} className="block w-full space-y-1 text-left disabled:opacity-50"
              onClick={() => void perform(async () => { setSelected(await requestJson<Document>(`/api/local-knowledge?document_id=${item.document_id}`)); })}>
               <span className="block font-medium">{item.title}</span><span className="block break-all text-xs text-slate-500">{item.repo_url || "未归属仓库"} · {item.source_ref} · {item.chunk_count} 个片段 · SHA-256 {item.content_hash.slice(0, 12)}</span>
            </button>
            <div className="flex items-center justify-between gap-3 text-xs">
              <span className={item.active ? "text-emerald-700" : "text-slate-500"}>{item.active ? "当前检索版本" : "历史版本 · 不参与新检索"}</span>
              {!item.active && <button disabled={busy} onClick={() => void perform(() => activateVersion(item.document_id))} className="rounded border px-2 py-1 text-indigo-700 disabled:opacity-50">设为当前</button>}
            </div>
          </div>)}
          {page && <div className="flex gap-4 text-sm"><button disabled={busy || page.offset === 0} onClick={() => void perform(() => loadPage(Math.max(0, page.offset - 5)))}>上一页</button><span>共 {page.total} 份</span><button disabled={busy || page.offset + 5 >= page.total} onClick={() => void perform(() => loadPage(page.offset + 5))}>下一页</button></div>}
          {selected && <details open className="space-y-2 rounded-xl bg-slate-50 p-4"><summary className="cursor-pointer font-medium">文档详情：{selected.title}</summary>
             <p className="text-xs">{selected.repo_url || "未归属仓库"} · {selected.active ? "当前检索版本" : "历史版本，仅用于回看"}</p>
            {!selected.active && <button disabled={busy} onClick={() => void perform(() => activateVersion(selected.document_id))} className="rounded border px-2 py-1 text-xs text-indigo-700">设为当前</button>}
            <p className="break-all font-mono text-xs">{selected.document_id}<br />{selected.content_hash}</p>
            <pre className="max-h-72 overflow-auto whitespace-pre-wrap break-words text-sm">{selected.content}</pre></details>}
        </section>
      </div>
      <section className="space-y-4 rounded-2xl border bg-white p-6">
        <h2 className="text-xl font-semibold">检索原文片段</h2>
        <form className="flex gap-3" onSubmit={(event) => { event.preventDefault(); void perform(async () => {
           setResults(null); const params = new URLSearchParams({ action: "search", q: query, repo_url: repoUrl, limit: "5" });
          setResults(await requestJson<Search>(`/api/local-knowledge?${params}`));
         }); }}><label className="sr-only" htmlFor="knowledge-query">检索关键词</label><input id="knowledge-query" required maxLength={500} disabled={busy} value={query} onChange={(event) => setQuery(event.target.value)} placeholder="例如：启动后端、report_saved、CI 日志" className="min-w-0 flex-1 rounded-lg border p-3" /><button disabled={busy || !query.trim()} className="rounded-lg bg-indigo-600 px-4 py-2 text-white disabled:opacity-50">检索</button></form>
        <p className="text-xs text-slate-500">当前范围：{repoUrl.trim() || "未归属仓库资料"}。只检索该范围内各来源的当前版本；切换版本后请重新检索。聊天时在本轮问题写出仓库 URL，Agent 才能检索该仓库文档。</p>
        {results && <>
          <p className="text-sm text-slate-600">范围：{results.repo_url || "未归属仓库"} · 分词：{results.terms.join(" / ")} · 引擎 {results.engine} · 向量 {results.embedding_mode ?? "旧记录"} · 重排 {results.rerank_mode ?? "旧记录"}</p>
          {results.hits.length === 0 && <p>没有匹配片段。可以换用文档中的关键词；未命中不代表资料一定不存在。</p>}
          {results.hits.map((hit) => <article key={hit.citation_id} className="space-y-3 rounded-xl border p-4">
            <h3 className="font-medium">{hit.title} · 第 {hit.start_line}～{hit.end_line} 行</h3>
            <p className="break-all text-xs text-slate-500">{hit.repo_url || "未归属仓库"} · {hit.source_ref} · 版本 {hit.content_hash.slice(0, 12)} · 混合分数 {(-hit.rank).toFixed(5)} · 向量 {hit.vector_score?.toFixed(3) ?? "旧记录"}</p>
            <p className="break-all font-mono text-xs text-indigo-700">{hit.citation_id}</p>
            <pre className="overflow-x-auto whitespace-pre-wrap break-words rounded-lg bg-slate-900 p-4 text-sm text-slate-100">{hit.content}</pre>
          </article>)}
          <ul className="list-disc space-y-1 rounded-lg bg-amber-50 p-5 pl-8 text-xs text-amber-900">{results.limitations.map((item, index) => <li key={index}>{item}</li>)}</ul>
        </>}
      </section>
    </div>
  </main>;
}
