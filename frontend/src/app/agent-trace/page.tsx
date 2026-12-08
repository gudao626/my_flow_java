"use client";

import Link from "next/link";
import { useEffect, useRef, useState } from "react";

type RunStart = { agent_run_id: string; status: string; events_url: string };
type RunEvent = { seq?: number; event_type?: string; task_name?: string; status?: string; message?: string; occurred_at?: string };
type Task = { task_run_id: string; task_type: string; task_name: string; sequence_no: number; status: string; duration_ms?: number; error_kind?: string };
type RunDetail = { agent_run_id: string; agent_type: string; status: string; started_at?: string; finished_at?: string; duration_ms?: number; workflow?: { workflow_run_id: string; workflow_type: string; status: string; source_url?: string }; tasks: Task[]; events: RunEvent[] };

const button = "rounded-lg border px-4 py-2 text-sm hover:bg-slate-100 disabled:cursor-not-allowed disabled:opacity-40";

async function requestJson<T>(url: string, init?: RequestInit): Promise<T> {
  const response = await fetch(url, { ...init, cache: "no-store" });
  const data = await response.json() as T & { detail?: unknown };
  if (!response.ok) throw new Error(typeof data.detail === "string" ? data.detail : `请求失败 (${response.status})`);
  return data;
}

/** 运行轨迹工作台：演示异步启动、SSE 增量事件、结束后的数据库聚合详情。 */
export default function AgentTracePage() {
  const [kind, setKind] = useState<"chat" | "workflow">("chat");
  const [message, setMessage] = useState("请查询当前 UTC 时间，并说明工具调用过程。");
  const [prUrl, setPrUrl] = useState("");
  const [jobUrl, setJobUrl] = useState("");
  const [issueUrl, setIssueUrl] = useState("");
  const [runId, setRunId] = useState("");
  const [events, setEvents] = useState<RunEvent[]>([]);
  const [detail, setDetail] = useState<RunDetail | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const source = useRef<EventSource | null>(null);

  useEffect(() => () => source.current?.close(), []);

  function closeStream() { source.current?.close(); source.current = null; }

  function openStream(id: string) {
    closeStream();
    const stream = new EventSource(`/api/local-agent-runs?run_id=${encodeURIComponent(id)}&action=events`);
    source.current = stream;
    const accept = (event: MessageEvent<string>) => {
      try {
        const item = JSON.parse(event.data) as RunEvent;
        setEvents((old) => old.some((row) => row.seq !== undefined && row.seq === item.seq) ? old : [...old, item]);
        if (item.event_type === "agent_completed") {
          stream.close(); source.current = null;
          void loadDetail(id);
        }
      } catch { setError("收到无法解析的 SSE 事件。"); }
    };
    // Java 端使用语义化 event name，不能只依赖 EventSource.onmessage。
    ["agent_started", "workflow_started", "task_started", "task_completed", "workflow_completed", "agent_completed", "run_state"]
      .forEach((name) => stream.addEventListener(name, accept));
    stream.onerror = () => {
      // 结束后的历史回放会正常触发 close；运行中错误才提示用户。
      if (source.current === stream) setError("SSE 连接中断，可点击“重新订阅”从数据库游标回放。");
    };
  }

  async function loadDetail(id = runId) {
    if (!id) return;
    const result = await requestJson<RunDetail>(`/api/local-agent-runs?run_id=${encodeURIComponent(id)}`);
    setDetail(result);
    if (result.events.length > 0) setEvents(result.events);
  }

  async function start() {
    setBusy(true); setError(""); setDetail(null); setEvents([]); closeStream();
    try {
      const body = kind === "chat"
        ? { kind, message }
        : { kind, pr_url: prUrl, job_url: jobUrl, ...(issueUrl.trim() ? { issue_url: issueUrl } : {}) };
      const result = await requestJson<RunStart>("/api/local-agent-runs", {
        method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(body),
      });
      setRunId(result.agent_run_id);
      openStream(result.agent_run_id);
    } catch (cause) { setError(cause instanceof Error ? cause.message : "启动失败"); }
    finally { setBusy(false); }
  }

  return <main className="min-h-screen bg-slate-50 p-6 text-slate-900 md:p-10">
    <div className="mx-auto max-w-6xl space-y-6">
      <header>
        <Link href="/agent-lab" className="text-sm font-medium text-indigo-600">← 返回执行工作台</Link>
        <p className="mt-5 text-sm font-semibold text-indigo-600">MY GIT FLOW · OBSERVABILITY</p>
        <h1 className="mt-2 text-3xl font-bold">SSE 实时进度与 Agent 运行轨迹</h1>
        <p className="mt-2 text-sm text-slate-600">AgentRun 是一次完整执行，WorkflowRun 是其中的协作图，TaskRun 是模型、工具和节点级步骤。</p>
      </header>
      {error && <p role="alert" className="rounded-xl bg-red-50 p-4 text-red-700">{error}</p>}
      <section className="space-y-4 rounded-2xl border bg-white p-6">
        <div className="flex flex-wrap gap-2">
          <button className={kind === "chat" ? "rounded-lg bg-indigo-600 px-4 py-2 text-sm text-white" : button} onClick={() => setKind("chat")}>Chat Agent</button>
          <button className={kind === "workflow" ? "rounded-lg bg-indigo-600 px-4 py-2 text-sm text-white" : button} onClick={() => setKind("workflow")}>PR × CI Workflow</button>
        </div>
        {kind === "chat" ? <>
          <label className="block text-sm font-medium" htmlFor="trace-message">任务描述</label>
          <textarea id="trace-message" className="min-h-28 w-full rounded-lg border p-3" maxLength={8000} value={message} onChange={(e) => setMessage(e.target.value)} />
        </> : <div className="grid gap-3 md:grid-cols-2">
          <input className="rounded-lg border p-3" placeholder="GitHub PR URL" value={prUrl} onChange={(e) => setPrUrl(e.target.value)} />
          <input className="rounded-lg border p-3" placeholder="GitHub Actions Job URL" value={jobUrl} onChange={(e) => setJobUrl(e.target.value)} />
          <input className="rounded-lg border p-3 md:col-span-2" placeholder="可选 Issue URL" value={issueUrl} onChange={(e) => setIssueUrl(e.target.value)} />
        </div>}
        <div className="flex flex-wrap gap-3">
          <button className="rounded-lg bg-indigo-600 px-4 py-2 text-sm text-white hover:bg-indigo-700 disabled:opacity-40" disabled={busy} onClick={() => void start()}>{busy ? "正在启动…" : "启动并订阅 SSE"}</button>
          <button className={button} disabled={!runId} onClick={() => { setError(""); openStream(runId); }}>重新订阅</button>
          <button className={button} disabled={!runId} onClick={() => void loadDetail()}>读取持久化详情</button>
        </div>
        {runId && <p className="break-all rounded-lg bg-slate-50 p-3 font-mono text-xs">AgentRun: {runId}</p>}
      </section>
      <div className="grid gap-6 lg:grid-cols-2">
        <section className="rounded-2xl border bg-white p-6">
          <h2 className="text-lg font-semibold">实时事件流（SSE）</h2>
          <div className="mt-4 max-h-[28rem] space-y-2 overflow-y-auto">
            {events.length === 0 && <p className="text-sm text-slate-500">启动任务后，agent_started、task_started、task_completed 等事件会逐条出现。</p>}
            {events.map((event, index) => <div key={`${event.seq ?? "local"}-${index}`} className="rounded-lg border-l-4 border-indigo-400 bg-slate-50 p-3 text-sm">
              <div className="flex justify-between gap-3"><span className="font-semibold">{event.event_type ?? "event"}</span><span className="text-xs text-slate-500">#{event.seq ?? "-"}</span></div>
              <p className="mt-1">{event.message} · <span className="text-slate-600">{event.status}</span></p>
              {event.occurred_at && <p className="mt-1 text-xs text-slate-400">{event.occurred_at}</p>}
            </div>)}
          </div>
        </section>
        <section className="rounded-2xl border bg-white p-6">
          <h2 className="text-lg font-semibold">持久化运行详情</h2>
          {!detail ? <p className="mt-4 text-sm text-slate-500">任务结束或点击“读取持久化详情”后查看。</p> : <>
            <p className="mt-3 text-sm">{detail.agent_type} · <span className="font-semibold">{detail.status}</span> · {detail.duration_ms ?? 0} ms</p>
            {detail.workflow && <p className="mt-2 rounded-lg bg-indigo-50 p-3 text-sm">WorkflowRun：{detail.workflow.workflow_type} · {detail.workflow.status}</p>}
            <h3 className="mt-5 font-medium">TaskRun ({detail.tasks.length})</h3>
            <div className="mt-2 space-y-2">{detail.tasks.map((task) => <div key={task.task_run_id} className="rounded-lg border p-3 text-sm"><div className="flex justify-between"><span>{task.sequence_no}. {task.task_name}</span><span>{task.status}</span></div><p className="text-xs text-slate-500">{task.task_type} · {task.duration_ms ?? 0} ms{task.error_kind ? ` · ${task.error_kind}` : ""}</p></div>)}</div>
          </>}
        </section>
      </div>
      <p className="text-xs text-slate-500">当前实现使用 MySQL 保存事件、SseEmitter 在单实例内实时推送；刷新或断线后可通过 seq 游标从数据库回放，跨实例广播仍需 Redis/Kafka。</p>
    </div>
  </main>;
}
