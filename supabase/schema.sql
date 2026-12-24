-- HuntArts — The Surprise Project
-- Run this in Supabase SQL Editor for the project connected to this deployment.

create table if not exists public.surprises (
  id text primary key check (id ~ '^[a-f0-9]{32}$'),
  sender_name text not null check (char_length(sender_name) between 1 and 40),
  recipient_name text not null check (char_length(recipient_name) between 1 and 40),
  message text not null check (char_length(message) between 1 and 360),
  occasion text not null check (occasion in ('christmas', 'birthday', 'graduation', 'valentines', 'celebration')),
  theme text not null check (theme in ('gold', 'cream', 'night')),
  font text not null check (font in ('classic', 'modern')),
  delete_token_hash text not null,
  created_at timestamptz not null default now(),
  deleted_at timestamptz
);

alter table public.surprises enable row level security;

-- All access goes through the Vercel server-side API using the service-role key.
-- Do not create public/anon policies for this table.
revoke all on table public.surprises from anon, authenticated;
grant all on table public.surprises to service_role;

create index if not exists surprises_created_at_idx
  on public.surprises (created_at desc);

comment on table public.surprises is
  'Private storage for HuntArts personalised surprise cards. Public access is mediated by the Vercel API.';
