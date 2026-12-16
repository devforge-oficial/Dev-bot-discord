create table if not exists public.users (
  discord_id text primary key,
  discord_username text not null,
  github_login text,
  github_token_enc text,
  github_connected_at timestamptz,
  created_at timestamptz not null default now(),
  last_seen_at timestamptz not null default now()
);
create table if not exists public.request_logs (
  id bigint generated always as identity primary key,
  discord_id text not null references public.users(discord_id) on delete cascade,
  action text not null,
  created_at timestamptz not null default now()
);
create index if not exists request_logs_user_created_idx on public.request_logs(discord_id, created_at desc);
create table if not exists public.oauth_states (
  state text primary key,
  discord_id text not null references public.users(discord_id) on delete cascade,
  expires_at timestamptz not null,
  created_at timestamptz not null default now()
);
create table if not exists public.project_requests (
  id bigint generated always as identity primary key,
  discord_id text not null references public.users(discord_id) on delete cascade,
  action text not null check (action in ('create_repo','create_file','edit_file')),
  payload jsonb not null,
  status text not null default 'pending' check (status in ('pending','approved','rejected')),
  reviewed_by text,
  reviewed_at timestamptz,
  created_at timestamptz not null default now()
);
create index if not exists project_requests_status_created_idx on public.project_requests(status, created_at);
create table if not exists public.activity_logs (
  id bigint generated always as identity primary key,
  discord_id text not null,
  action text not null,
  details jsonb not null default '{}'::jsonb,
  created_at timestamptz not null default now()
);

alter table public.users enable row level security;
alter table public.request_logs enable row level security;
alter table public.oauth_states enable row level security;
alter table public.project_requests enable row level security;
alter table public.activity_logs enable row level security;
-- Sem políticas públicas. Somente backend confiável com service_role acessa essas tabelas.
