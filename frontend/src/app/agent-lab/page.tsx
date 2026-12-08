"use client";

import { useEffect, useState } from "react";
import Link from "next/link";

type ToolEvent = {
  round: number; tool_name: string; status: string; cached: boolean; duration_ms: number;
};
type Execution = {
  trace_id: string; duration_ms: number; model_calls: number; tool_rounds: number;
  tool_calls_used: number; tools_executed: number; finish_reason: string; tools: ToolEvent[];
  memory_status?: string; memory_repo_url?: string | null; memory_ids?: string[];
  history_messages_dropped?: number; tool_results_truncated?: number;
  model_message_chars?: number; context_budget_mode?: string;
};
type ExecutionPage = { total: number; limit: number; offset: number; items: Execution[] };
type ChatResult = { reply: string; execution: Execution; execution_saved: boolean; warnings: string[] };
const PAGE_SIZE = 5;
const button = "rounded-lg border px-4 py-2 text-sm hover:bg-slate-100 disabled:opacity-40 disabled:cursor-not-allowed";

async function requestJson<T>(url: string, init?: RequestInit): Promise<T> {
  const response = await fetch(url, { ...init, cache: "no-store" });
  const data = await response.json() as { detail?: unknown };
  if (!response.ok) throw new Error(typeof data.detail === "string" ? data.detail : `请求失败 (${response.status})`);
  return data as T;
}

export default function AgentLab() {
  const [message, setMessage] = useState("请调用 get_utc_time 查询当前 UTC 时间。");
  const [reply, setReply] = useState("");
  const [selected, setSelected] = useState<Execution | null>(null);
  const [page, setPage] = useState<ExecutionPage | null>(null);
  const [filter, setFilter] = useState("");
  const [busy, setBusy] = useState(true);
  const [error, setError] = useState("");
  const [saved, setSaved] = useState<boolean | null>(null);
  const [warnings, setWarnings] = useState<string[]>([]);
  const [historyError, setHistoryError] = useState("");

  useEffect(() => {
    // 页面刷新后 React 内存状态会清空，必须主动从数据库接口恢复列表。
    // 组件卸载或开发模式重跑 effect 时，取消旧请求，避免旧响应覆盖新状态。
    const controller = new AbortController();
    void requestJson<ExecutionPage>(`/api/local-agent?limit=${PAGE_SIZE}&offset=0`, {
      signal: controller.signal,
    }).then((result) => {
      if (!controller.signal.aborted) setPage(result);
    }).catch((cause: unknown) => {
      if (!controller.signal.aborted) setHistoryError(cause instanceof Error ? cause.message : "历史加载失败，请手动刷新。");
    }).finally(() => {
      if (!controller.signal.aborted) setBusy(false);
    });
    return () => controller.abort();
  }, []);

  // 所有按钮共用忙碌状态，避免并发请求覆盖当前选择和分页结果。
  async function perform(action: () => Promise<void>) {
    setBusy(true); setError("");
    try { await action(); }
    catch (cause) { setError(cause instanceof Error ? cause.message : "请求失败"); }
    finally { setBusy(false); }
  }

  async function loadHistory(offset: number, reason = filter) {
    const params = new URLSearchParams({ limit: String(PAGE_SIZE), offset: String(offset) });
    if (reason) params.set("finish_reason", reason);
    setPage(await requestJson<ExecutionPage>(`/api/local-agent?${params}`));
    setHistoryError("");
  }

  return (
    <main className="min-h-screen bg-slate-50 p-6 text-slate-900 md:p-10">
      <div className="mx-auto max-w-6xl space-y-6">
        <header>
          <p className="text-sm font-semibold text-indigo-600">MY GIT FLOW · AGENT LAB</p>
          <h1 className="mt-2 text-3xl font-bold">研发协作 · 执行工作台</h1>
          <p className="mt-2 text-sm text-slate-600">发送独立任务，查看工具处理记录和已保存的执行历史。</p>
          <Link href="/pr-review" className="mt-3 inline-block text-sm font-medium text-indigo-600">进入结构化 PR 审查 →</Link>
          <Link href="/ci-debug" className="ml-5 mt-3 inline-block text-sm font-medium text-indigo-600">进入 CI 日志诊断 →</Link>
          <Link href="/issue-triage" className="ml-5 mt-3 inline-block text-sm font-medium text-indigo-600">进入 Issue 智能分诊 →</Link>
          <Link href="/knowledge" className="ml-5 mt-3 inline-block text-sm font-medium text-indigo-600">进入项目知识库 →</Link>
          <Link href="/workflows" className="ml-5 mt-3 inline-block text-sm font-medium text-indigo-600">进入 PR × CI 协作图 →</Link>
          <Link href="/repo-health" className="ml-5 mt-3 inline-block text-sm font-medium text-indigo-600">进入仓库健康全景 →</Link>
          <Link href="/repo-code" className="ml-5 mt-3 inline-block text-sm font-medium text-indigo-600">进入仓库代码证据 →</Link>
          <Link href="/weekly-reports" className="ml-5 mt-3 inline-block text-sm font-medium text-indigo-600">进入研发周报 →</Link>
          <Link href="/action-drafts" className="ml-5 mt-3 inline-block text-sm font-medium text-indigo-600">进入 Issue 评论安全草稿 →</Link>
          <Link href="/project-memories" className="ml-5 mt-3 inline-block text-sm font-medium text-indigo-600">进入项目长期记忆 →</Link>
          <Link href="/agent-trace" className="ml-5 mt-3 inline-block text-sm font-medium text-indigo-600">进入 SSE 运行轨迹 →</Link>
          <Link href="/runtime" className="ml-5 mt-3 inline-block text-sm font-medium text-indigo-600">进入 MCP / Skill Runtime →</Link>
        </header>
        {error && <p role="alert" className="rounded-xl bg-red-50 p-4 text-red-700">{error}</p>}
        <div className="grid gap-6 lg:grid-cols-2">
          <section className="space-y-4 rounded-2xl border bg-white p-6">
            <h2 className="text-lg font-semibold">发起任务</h2>
            <label htmlFor="task" className="block text-sm">任务描述或 PR 查询要求</label>
            <textarea id="task" className="min-h-36 w-full rounded-lg border p-3" value={message}
              maxLength={8000} disabled={busy} onChange={(event) => setMessage(event.target.value)} />
            <button className={button} disabled={busy || !message.trim()} onClick={() => void perform(async () => {
              setReply(""); setSelected(null); setSaved(null); setWarnings([]); setHistoryError("");
              const result = await requestJson<ChatResult>("/api/local-agent", {
                method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ message }),
              });
              setReply(result.reply); setSelected(result.execution);
              setSaved(result.execution_saved); setWarnings(result.warnings);
              // 刷新失败不能把已成功的聊天显示成失败，更不能自动重新调用模型。
              if (result.execution_saved) {
                try { await loadHistory(0); }
                catch { setHistoryError("回答和保存已完成，但历史刷新失败；可手动刷新，不必重发任务。"); }
              }
            })}>{busy ? "正在处理…" : "执行任务"}</button>
            {/* React 按普通文本显示模型回复，不把不可信 HTML 插入页面。 */}
            {reply && <div className="whitespace-pre-wrap break-words rounded-lg bg-slate-50 p-4 text-sm">{reply}</div>}
            {saved !== null && <p role="status" className={saved ? "text-sm text-emerald-700" : "text-sm text-amber-700"}>
              {saved ? "执行摘要已保存，可在历史中查看。" : "回答成功，但执行摘要未保存。"}
            </p>}
            {warnings.map((warning, index) => <p key={index} className="rounded-lg bg-amber-50 p-3 text-sm text-amber-800">{warning}</p>)}
          </section>
          <section className="space-y-4 rounded-2xl border bg-white p-6">
            <h2 className="text-lg font-semibold">执行历史</h2>
            {historyError && <p role="alert" className="text-sm text-amber-700">{historyError}</p>}
            <div className="flex flex-wrap gap-2">
              <select aria-label="结束原因" className="rounded-lg border p-2" disabled={busy} value={filter}
                onChange={(event) => {
                  const value = event.target.value; setFilter(value); setPage(null);
                  void perform(() => loadHistory(0, value));
                }}>
                <option value="">全部记录</option><option value="completed">正常结束</option>
                <option value="tool_budget_exhausted">预算耗尽</option>
              </select>
              <button className={button} disabled={busy} onClick={() => void perform(() => loadHistory(0))}>刷新历史</button>
            </div>
            {!page && <p className="text-sm text-slate-500">{busy ? "正在读取执行历史…" : "历史尚未加载，可点击刷新重试。"}</p>}
            {page?.items.length === 0 && <p className="text-sm text-slate-500">暂无符合条件的记录。</p>}
            {page?.items.map((item) => <button key={item.trace_id} disabled={busy}
              className="block w-full rounded-lg border p-3 text-left hover:bg-indigo-50 disabled:opacity-40"
              onClick={() => void perform(async () => {
                setSelected(await requestJson<Execution>(`/api/local-agent?trace_id=${item.trace_id}`));
              })}>
              <span className="block truncate font-mono text-xs">{item.trace_id}</span>
              <span className="text-sm">{item.finish_reason} · {item.model_calls} 次模型调用 · {item.duration_ms} ms</span>
            </button>)}
            {page && <div className="flex items-center gap-3">
              <button className={button} disabled={busy || page.offset === 0}
                onClick={() => void perform(() => loadHistory(Math.max(0, page.offset - PAGE_SIZE)))}>上一页</button>
              <span className="text-sm">共 {page.total} 条</span>
              <button className={button} disabled={busy || page.offset + page.limit >= page.total}
                onClick={() => void perform(() => loadHistory(page.offset + PAGE_SIZE))}>下一页</button>
            </div>}
          </section>
        </div>
        <section className="rounded-2xl border bg-white p-6">
          <h2 className="text-lg font-semibold">执行详情</h2>
          {!selected ? <p className="mt-3 text-sm text-slate-500">执行任务或选择历史记录后查看。</p> : <>
            <p className="mt-3 break-all font-mono text-xs">{selected.trace_id}</p>
            <p className="my-3 text-sm">模型 {selected.model_calls} 次 · 工具 {selected.tool_rounds} 轮 · 占用 {selected.tool_calls_used} 个名额 · 执行尝试 {selected.tools_executed} 次 · {selected.finish_reason}</p>
            {selected.memory_status && <div className="mb-3 rounded-lg bg-indigo-50 p-3 text-sm"><p>预加载记忆：{selected.memory_status} · {selected.memory_ids?.length ?? 0} 条</p>{selected.memory_repo_url && <p className="break-all text-xs text-slate-600">仓库：{selected.memory_repo_url}</p>}{selected.memory_ids?.map(id=><p key={id} className="break-all font-mono text-xs text-slate-600">M:{id}</p>)}</div>}
            {selected.context_budget_mode && <div className="mb-3 rounded-lg bg-amber-50 p-3 text-sm"><p>上下文预算：末次模型消息约 {selected.model_message_chars ?? 0} 字符 · 丢弃历史消息 {selected.history_messages_dropped ?? 0} 条 · 截断工具结果 {selected.tool_results_truncated ?? 0} 条</p><p className="mt-1 text-xs text-slate-600">这是消息 JSON 的字符估算，不是模型 Token 数；不包含工具定义和回复预留。</p></div>}
            <p className="mb-3 text-xs text-slate-500">completed 表示工具处理完成，不代表 CI 通过。历史只保存执行摘要，不恢复聊天正文。</p>
            {selected.tools.length === 0 ? <p className="text-sm">本次未调用工具。</p> :
              <div className="overflow-x-auto"><table className="w-full text-left text-sm">
                <thead><tr>{["轮次", "工具", "状态", "缓存", "耗时"].map((title) => <th key={title} className="border-b p-2">{title}</th>)}</tr></thead>
                <tbody>{selected.tools.map((tool, index) => <tr key={index}>
                  <td className="p-2">{tool.round}</td><td className="p-2">{tool.tool_name}</td>
                  <td className="p-2">{tool.status}</td><td className="p-2">{tool.cached ? "命中" : "否"}</td><td className="p-2">{tool.duration_ms} ms</td>
                </tr>)}</tbody>
              </table></div>}
          </>}
        </section>
      </div>
    </main>
  );
}
