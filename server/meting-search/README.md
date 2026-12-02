# MeTing search service

This small self-hosted endpoint adds the `type=search` route used by Pull Up.
It adapts the reference [`blogink-lab/meting-api-old`](https://github.com/blogink-lab/meting-api-old)
implementation, but keeps the public surface narrow: only `search`, `url`,
`pic`, and `lrc` are accepted, and only the Netease provider is enabled.

The endpoint requires a public HTTPS URL because Android blocks cleartext
traffic for this app. The included Compose file binds Apache to loopback only;
put the supplied Nginx TLS reverse proxy in front of it. Do not expose port
`18081` directly to the Internet.

## Deploy

1. Point a DNS name such as `music-api.example.com` at the server and obtain a
   valid TLS certificate for it. The Nginx example assumes certificates exist
   under `/etc/letsencrypt/live/music-api.example.com/`.
2. Copy this directory to the server, copy `.env.example` to `.env`, and set
   `METING_PUBLIC_BASE_URL` to the exact public endpoint, for example
   `https://music-api.example.com/meting/` (with a trailing slash).
3. Build and start the service:

   ```sh
   docker compose up -d --build
   docker compose ps
   ```

4. Add `nginx/limit_req_zone.conf.example` inside Nginx's `http {}` context.
   Copy `nginx/server.conf.example`, replace the example domain and certificate
   paths, then validate and reload Nginx:

   ```sh
   sudo nginx -t
   sudo systemctl reload nginx
   ```

### Ubuntu host deployment

If the server cannot pull the PHP image from Docker Hub, run PHP-FPM and Nginx
from Ubuntu packages instead. The included host configs use a dedicated
read-only PHP-FPM pool and expose only the `/meting/` route.

1. Install the runtime and copy this directory to `/opt/meting-search`:

   ```sh
   sudo apt-get update
   sudo apt-get install -y nginx php-fpm php-cli php-curl php-bcmath certbot
   sudo install -d -o root -g root -m 0755 /opt/meting-search
   ```

2. Copy `php-fpm-pool.conf.example` to the PHP-FPM pool directory for the
   installed PHP version. Replace `music-api.example.com` with the public
   domain in both this pool file and the Nginx examples. Enable
   `nginx/limit_req_zone.conf.example` under `/etc/nginx/conf.d/` and use
   `nginx/host-http.conf.example` as the initial site. Disable the packaged
   default site only if this is a fresh Nginx install.

3. Create `/var/www/certbot`, validate and reload Nginx, then issue a
   certificate after public TCP port 80 is reachable:

   ```sh
   sudo install -d -o www-data -g www-data -m 0755 /var/www/certbot
   sudo nginx -t && sudo systemctl restart php8.1-fpm nginx
   sudo certbot certonly --webroot -w /var/www/certbot \
     -d music-api.example.com --email admin@example.com --agree-tos --non-interactive
   ```

4. Replace the initial site with `nginx/host-server.conf.example`, validate,
   and reload. Confirm the certificate can renew with
   `sudo certbot renew --dry-run`.

The host deployment does not use `.env`; set `METING_PUBLIC_BASE_URL` in the
dedicated PHP-FPM pool. Keep `/opt/meting-search` owned by root and readable by
the `www-data` worker. Do not expose the PHP-FPM socket or the Docker variant's
port `18081` publicly.

The included Nginx config binds the public route to one fixed host, rate-limits
search, URL, and lyric requests by client IP, disables access logs for search
queries, and forwards only `/meting/`. Lightweight image redirects are excluded
from that upstream-call limit so result grids can load normally. The app does not need CORS,
and no static API token is embedded in the APK; a token shipped in a client app
could be extracted. If another proxy sits in front of Nginx, configure its real
client-IP ranges before relying on per-IP limits.

## Verify

Search returns the Meting array shape expected by the Android client:

```sh
curl -fsS 'https://music-api.example.com/meting/?server=netease&type=search&id=%E6%99%B4%E5%A4%A9&limit=3'
```

For a returned song, its `url`, `pic`, and `lrc` fields point back to this
service. The URL and cover handlers issue restricted HTTPS redirects; lyrics
are returned as plain text. The app itself still resolves playback through its
selected API provider, so a search result does not claim that every title has a
playable stream.

After the HTTPS endpoint passes the smoke test, build the app with the same
base URL. This property changes search only; playlist and playback calls keep
their existing endpoints:

```powershell
.\gradlew.bat :app:assembleDebug -PmetingSearchApiBaseUrl=https://music-api.example.com/meting/
```

## Scope and limits

- Only GET is supported. Search keywords are limited to 100 Unicode characters,
  page is limited to 1–100, and page size to 1–30.
- Song, cover, and lyric IDs must be positive decimal IDs. Arbitrary upstream
  hosts and Meting provider names are rejected.
- The upstream `Meting` 1.5.10 code is old. TLS peer and hostname verification
  are enabled here, Netease API URLs use HTTPS, and upstream failures are
  returned without exposing PHP warnings or response bodies. Platform API
  changes can still break search; self-hosting controls the adapter, not the
  music platform.
- Nginx limits are an abuse control, not authentication. Monitor request volume
  and tighten the rate for the server's capacity.

The adapted upstream code retains its MIT notices; see `NOTICE.md`,
`LICENSE.fork`, and `LICENSE.Meting`.
