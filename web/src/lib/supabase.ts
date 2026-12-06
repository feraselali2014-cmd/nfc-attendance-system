import { createClient, type SupabaseClient } from '@supabase/supabase-js';

const url = import.meta.env.VITE_SUPABASE_URL as string | undefined;
const anonKey = import.meta.env.VITE_SUPABASE_ANON_KEY as string | undefined;

export const isConfigured = Boolean(url && anonKey && url.startsWith('http'));

// Only the public anon key is used in the browser. Data access is restricted
// by Row Level Security and by the SECURITY DEFINER functions in the database.
export const supabase: SupabaseClient = createClient(url || 'https://not-configured.invalid', anonKey || 'not-configured', {
  auth: { persistSession: true, autoRefreshToken: true },
});

/** Throws a readable English error for a failed Supabase call. */
export function check<T>(res: { data: T; error: { message: string } | null }): T {
  if (res.error) throw new Error(res.error.message);
  return res.data;
}

/** Calls a database function (RPC) and throws on error. */
export async function rpc<T = unknown>(fn: string, params: Record<string, unknown> = {}): Promise<T> {
  const { data, error } = await supabase.rpc(fn, params);
  if (error) throw new Error(error.message);
  return data as T;
}

/** Reads all rows of a query in pages of 1000 (PostgREST default limit). */
export async function fetchAll<T>(build: (from: number, to: number) => PromiseLike<{ data: T[] | null; error: { message: string } | null }>): Promise<T[]> {
  const out: T[] = [];
  for (let from = 0; ; from += 1000) {
    const { data, error } = await build(from, from + 999);
    if (error) throw new Error(error.message);
    out.push(...(data ?? []));
    if (!data || data.length < 1000) break;
  }
  return out;
}
