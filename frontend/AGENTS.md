# Agents Architecture

## Overview

DeerFlow is built on a sophisticated agent-based architecture using the [LangGraph SDK](https://github.com/langchain-ai/langgraph) to enable intelligent, stateful AI interactions. This document outlines the agent system architecture, patterns, and best practices for working with agents in the frontend application.

## Architecture Overview

### Core Components

```
┌────────────────────────────────────────────────────────┐
│                    Frontend (Next.js)                  │
├────────────────────────────────────────────────────────┤
│  ┌──────────────┐    ┌──────────────┐    ┌──────────┐  │
│  │ UI Components│───▶│ Thread Hooks │───▶│ LangGraph│  │
│  │              │    │              │    │   SDK    │  │
│  └──────────────┘    └──────────────┘    └──────────┘  │
│         │                    │                  │      │
│         │                    ▼                  │      │
│         │            ┌──────────────┐           │      │
│         └───────────▶│ Thread State │◀──────────┘      │
│                      │  Management  │                  │
│                      └──────────────┘                  │
└────────────────────────────────────────────────────────┘
                              │
                              ▼
┌────────────────────────────────────────────────────────┐
│              LangGraph Backend (lead_agent)            │
│  ┌────────────┐  ┌──────────┐  ┌───────────────────┐   │
│  │Main Agent  │─▶│Sub-Agents│─▶│  Tools & Skills   │   │
│  └────────────┘  └──────────┘  └───────────────────┘   │
└────────────────────────────────────────────────────────┘
```

## Project Structure

```
src/
├── app/                    # Next.js App Router pages
│   ├── api/                # API routes
│   ├── workspace/          # Main workspace pages
│   └── mock/               # Mock/demo pages
├── components/             # React components
│   ├── ui/                 # Reusable UI components
│   ├── workspace/          # Workspace-specific components
│   ├── landing/            # Landing page components
│   └── ai-elements/        # AI-related UI elements
├── core/                   # Core business logic
│   ├── api/                # API client & data fetching
│   ├── artifacts/          # Artifact management
│   ├── config/              # App configuration
│   ├── i18n/               # Internationalization
│   ├── mcp/                # MCP integration
│   ├── messages/           # Message handling
│   ├── models/             # Data models & types
│   ├── settings/           # User settings
│   ├── skills/             # Skills system
│   ├── threads/            # Thread management
│   ├── todos/              # Todo system
│   └── utils/              # Utility functions
├── hooks/                  # Custom React hooks
├── lib/                    # Shared libraries & utilities
├── server/                 # Server-side code (Not available yet)
│   └── better-auth/        # Authentication setup (Not available yet)
└── styles/                 # Global styles
```

### Technology Stack

- **LangGraph SDK** (`@langchain/langgraph-sdk@1.5.3`) - Agent orchestration and streaming
- **LangChain Core** (`@langchain/core@1.1.15`) - Fundamental AI building blocks
- **TanStack Query** (`@tanstack/react-query@5.90.17`) - Server state management
- **React Hooks** - Thread lifecycle and state management
- **Shadcn UI** - UI components
- **MagicUI** - Magic UI components
- **React Bits** - React bits components

### Interaction Ownership

- `src/app/workspace/chats/[thread_id]/page.tsx` owns composer busy-state wiring.
- `src/core/threads/hooks.ts` owns pre-submit upload state and thread submission.
- `src/hooks/usePoseStream.ts` is a passive store selector; global WebSocket lifecycle stays in `App.tsx`.

## Resources

- [LangGraph Documentation](https://langchain-ai.github.io/langgraph/)
- [LangChain Core Concepts](https://js.langchain.com/docs/concepts)
- [TanStack Query Documentation](https://tanstack.com/query/latest)
- [Next.js App Router](https://nextjs.org/docs/app)

## Contributing

`/workflows` uses `/api/local-workflows` for the controlled optional Issue + PR + CI graph.
Display `planner_mode`, `planned_nodes` and `planner_warnings` when present; old reports may not contain these fields. The Planner is constrained by the backend and is not autonomous model planning.
`/repo-health` uses `/api/local-repo-health` for bounded GitHub repository snapshots. Show sample counts and pagination limits, keep partial warnings, and never imply sample counts are repository totals. History GET only reads saved MySQL snapshots; a save failure must leave the current downloadable report visible.
`/action-drafts` displays exact pending Issue comment text and target before explicit human confirmation. The approval key stays only in component state and is sent solely on confirm. Never auto-confirm, retry confirm, or present `unknown` as a failed write; GitHub may already contain the comment. Agent tools may create local drafts but cannot publish.
`/project-memories` manages pending, approved and revoked per-repository notes through `/api/local-project-memories`. Approval key stays in component state, is never placed in a URL, and is sent only on approve/revoke. Search only approved memories for the selected repository; show source references and never present a memory as live GitHub evidence.
`/agent-lab` execution details display memory_status, memory_repo_url and memory_ids when present. Old records may lack these fields. A matched memory only says approved historical notes were preloaded; it never proves that current GitHub facts are correct.
`/weekly-reports` reads saved local reports for one repository and UTC week. Keep report generation separate from explicit knowledge publication, show source IDs and historical-data limitations, and preserve an unsaved generated report for local download. Show backend schedule status and allow a key-protected manual trigger for the previous UTC week; configured schedules run in Java, not in the browser. Keep the approval key only in component state and send it only on publish or trigger. The page does not fetch live GitHub data.
`/agent-lab` also displays optional context budget metrics from the execution summary. They count serialized message characters, dropped session-history messages and truncated tool bodies, not exact model tokens or all request bytes. Old records may lack these fields.
PlannerPolicy and Observer are deterministic rules; Issue/PR/CI nodes reuse existing model analyses. PlannerPolicy validates allowed nodes, dependencies and budget before routing.
Issue URL is optional and must be same repo; never imply user-supplied Issue is verified as
associated with the PR. Issue failure does not prevent PR analysis.
Show partial results, failed/skipped stages, version assessment, save status and explicit
not_assessed merge readiness. Never label ready_for_human_review as merge approval.
`/agent-trace` starts asynchronous Chat/PR×CI runs through `/api/local-agent-runs`, then
subscribes to named SSE events (`agent_started`, `task_started`, `task_completed`,
`workflow_completed`, `agent_completed`). It must keep the AgentRun ID, display event
status as progress rather than merge approval, and offer a persisted-detail reload after
completion. The proxy must forward `text/event-stream` without calling `json()`; users
can reconnect with the server-side `seq` cursor. History GET never executes the graph or
calls upstream services. Preserve reports on list refresh failure.
The workflow page can query bounded Actions Job candidates by PR URL via GET
`/api/local-workflows?action=ci-jobs&pr_url=...`; show availability and limitations,
let the user select a Job, and keep manual Job URL entry. Discovery does not call a model
or run the graph. A candidate is not proof that all required checks are covered.

For a saved workflow detail, `/workflows` exposes a “规则评估” action. It calls
`/api/local-workflows?action=evaluation&run_id=...`, which proxies
`GET /api/workflows/{id}/evaluation`. This endpoint is read-only and deterministic:
it never re-runs the graph or calls GitHub/model APIs.

The workflow page also requests `/api/local-workflows?action=metrics` for the
read-only execution dashboard. Metrics are computed from the latest bounded
workflow history sample and must be labeled as operational indicators, not model
accuracy or merge approval.

The `/runtime` page is the MCP / Skill Runtime workbench. It discovers tools from
`/api/local-runtime?action=tools` and backend-defined skills from
`/api/local-runtime?action=skills`, then proxies calls to the local Java runtime.
Keep tool arguments as JSON objects, display `failed` and `timeout` as execution
states, and do not imply that a local adapter is a remote or stdio MCP server.
Skill runs must show the selected execution mode and per-call results; the backend
enforces the allowlist, call budget and timeout, so the browser must not invent
additional tool permissions.

The asynchronous workflow path uses `/api/local-agent-runs` and may report
`execution_mode=parallel_scheduler`. The backend scheduler runs independent Issue
and PR tasks concurrently, waits for PR before CI, and lets Observer summarize
partial failures. The UI should render this as progress/diagnostics, never as an
automatic merge approval. The legacy `/api/local-workflows` path remains the
serial LangGraph compatibility path.

`/knowledge` uses the fixed `/api/local-knowledge` proxy for document import,
paginated metadata/details and lexical search. File reading happens in the browser;
the backend receives user-provided text, never a server filesystem path or URL to fetch.
Render all imported/retrieved text escaped. Preserve successful import results if
refreshing the list fails. Search uses a MySQL term index and query-time BM25, not semantic/vector search. The optional GitHub repo_url scopes both imports and searches; an empty URL selects legacy unscoped documents. Only the current
document for each (repo_url, source_ref) is searchable; old versions remain viewable and can be
activated explicitly. New imports activate on success; duplicate imports do not activate.
After switching, clear old search results and keep successful responses on list refresh
failure. Search now displays a local hashed-vector baseline blended with BM25 by RRF and lightweight metadata reranking; this is not semantic Embedding/Milvus retrieval. Existing chat answers do not change. Rank is not confidence. The page never calls a model.

`/repo-code` uses `/api/local-repo-code` for read-only GitHub directory and file evidence.
Keep the returned commit_sha across navigation and file pages so the view stays on one
commit. Show source_url, line numbers, truncation and limitations. Render repository
content as escaped text. This page does not call a model or persist code.

`/issue-triage` uses `/api/local-issues` to generate structured Issue reports and
read persisted history/details. Display category, priority and complexity with their
evidence references; unknown is a valid result, not an error. Existing assignees are
GitHub metadata, not model recommendations. Never imply automatic Issue changes.
Keep report_saved separate from triage_status and preserve reports on history refresh
failure. History GET never calls the model or GitHub. analysis can be null when evidence
is insufficient. All model/Issue text is rendered as escaped text, never raw HTML.

`/ci-debug` displays a single Actions Job diagnosis through `/api/local-ci`.
The proxy unwraps Java Result like the other pages. Normal CI diagnosis results are
persisted in ci_diagnoses; report_saved and warnings must be displayed independently
of diagnosis status. GET proxies paginated history (optional job_url filter) and
diagnosis_id details; history reads never call the model or GitHub. Preserve a
generated report if refreshing history fails; never retry POST automatically.
Only claim saved when report_saved is true. Reports never execute fixes.

The `/pr-review` page displays structured findings, evidence, CI and limitations.
It may display optional head-commit code references and code_context_status; old reports
can lack both. Model findings still require verbatim PR patch evidence, and code links
are supporting context rather than proof that a conclusion is correct.
Its fixed `/api/local-review` proxy calls Java Spring Boot `/api/reviews`. Reports are
downloadable locally and persisted in the MySQL `reviews` table with independent
review IDs. `/api/local-review` GET proxies paginated history and report details.
History reads must never trigger a new model call. These are review reports,
not chat execution traces; the two histories remain separate.

The `/agent-lab` page connects the Java Spring Boot backend.
It consumes `execution_saved` and `warnings` independently from the answer.
History refresh errors must not discard successful answers or retry chat requests.
`src/app/api/local-agent/route.ts` proxies only chat and execution endpoints.
Set server-only `AGENT_BACKEND_URL` if the backend is not at localhost:8001.
The lab sends stateless tasks and displays persisted execution summaries; it
does not use the inherited LangGraph SDK chat protocol or restore chat text.

The R&D landing page uses task templates from `src/core/rd-tasks.ts`. The
composer pre-fills the selected template for a new chat without submitting it.

When adding new agent features:

1. Follow the established project structure
2. Add comprehensive TypeScript types
3. Implement proper error handling
4. Write tests for new functionality
5. Update this documentation
6. Follow the code style guide (ESLint + Prettier)

## License

This agent architecture is part of the DeerFlow project.
