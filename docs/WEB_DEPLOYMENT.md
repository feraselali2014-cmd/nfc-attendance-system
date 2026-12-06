# Web Dashboard: Local Use and Deployment

The dashboard is a static single-page application (HTML, CSS, JavaScript). It can be hosted on Vercel, Netlify, Cloudflare Pages, Azure Static Web Apps or any web server that serves `index.html` for unknown paths. Supported browsers: current Google Chrome and Microsoft Edge on Windows 11.

## 1. Configuration

Two public values are needed (Supabase **Project Settings > API**):

| Variable | Example |
|---|---|
| `VITE_SUPABASE_URL` | `https://YOUR-PROJECT-REF.supabase.co` |
| `VITE_SUPABASE_ANON_KEY` | the anon / public key |

They are embedded in the built JavaScript at build time, which is safe for the anon key. **Never** set the service-role key in any `VITE_` variable.

## 2. Run locally (Windows 11)

1. Install Node.js 20 or 22 LTS from https://nodejs.org.
2. In PowerShell:

```powershell
cd web
copy .env.example .env.local     # then edit .env.local with your two values
npm install
npm run dev                      # opens http://localhost:5173
```

Other commands: `npm test` (unit tests), `npm run build` (production build into `web/dist`).

## 3. Deploy to Vercel (recommended)

1. Put the project in a Git repository (GitHub, GitLab or Bitbucket) owned by the client.
2. In Vercel: **Add New > Project**, import the repository.
3. **Root Directory**: `web`. Framework preset: **Vite** (build command `npm run build`, output `dist`).
4. **Environment Variables**: add `VITE_SUPABASE_URL` and `VITE_SUPABASE_ANON_KEY` for Production (and Preview if used).
5. Deploy. `web/vercel.json` already contains the single-page-app rewrite and basic security headers.
6. Optional: add your own domain under **Settings > Domains**, then set it as Site URL in Supabase Authentication.

Note: Vercel's free Hobby plan is for personal, non-commercial use. For a company deployment use Vercel Pro or another host.

## 4. Deploy to another static host

1. Build locally with the environment variables set: `npm run build`.
2. Upload the contents of `web/dist` to the host.
3. Configure a fallback so every path serves `index.html`:
   - Netlify / Cloudflare Pages: the included `public/_redirects` file already does this.
   - IIS: add a URL Rewrite rule to `/index.html`.
   - nginx: `try_files $uri /index.html;`

## 5. After deployment

1. Open the URL and sign in with the administrator account.
2. If the page says "Configuration required", the environment variables were missing at build time: set them and redeploy.
3. If the page says "Access denied", the account has no ADMIN role: run `grant_app_role` (see `SUPABASE_SETUP.md`).
