# Deploying Delivery Mandate

Everything below is prepared in this repo. What is **not** done (it needs your accounts): creating the
GitHub repo, and getting a Linux server. Those are marked **YOU**.

```
your laptop --git push--> GitHub --(CI: tests + docker smoke test)--> green tick
                            |
                            +--webhook--> Jenkins (on the server) --docker compose--> running app
                                                                       https://<your-name>.duckdns.org
```

## What is in the repo

| File | What it does |
|---|---|
| `.github/workflows/ci.yml` | On every push: backend tests, Angular build, then builds the **real** Docker stack (Postgres, Kafka, all services, Caddy) on GitHub's machines, places an order through it and checks it. Free. Needs no server. |
| `Jenkinsfile` | The same checks in Jenkins, then deploys with `docker compose` on the server Jenkins runs on. |
| `docker-compose.prod.yml` | The production stack. Only Caddy is reachable from the internet (80/443). Postgres and Kafka are private. Refuses to start without secrets. |
| `deploy/Caddyfile` | HTTPS certificate (automatic, free) and routing: `/` is the app, `/api` is the gateway. |
| `deploy/smoke.sh` | Signs up an owner and a customer, opens a shop, places an order, waits for Kafka to confirm it. |
| `.env.example` | Every setting you must fill in. Copy to `.env`. |
| `docker-compose.yml` | Local all-in-one stack for a machine that can run Docker (default dev passwords, ports open). **Not for the internet.** |

## Step 1 (YOU): put the code on GitHub, see CI go green

1. Create an empty repository on github.com (no README). Public repos get unlimited free Actions minutes.
2. In this folder:
   ```
   git add .
   git commit -m "Delivery Mandate"
   git branch -M main
   git remote add origin https://github.com/<you>/<repo>.git
   git push -u origin main
   ```
3. Open the repo's **Actions** tab. The `CI` run has three jobs. When all are green, the whole
   system (including Kafka and Postgres in Docker) has been proven to work on a clean Linux machine,
   without your laptop and without any server.

If the `docker-stack` job fails, open it: the last step prints every container's logs. This Docker
setup has not been run on the author's machine (no Docker daemon there), so the first CI run is its first real test.

## Step 2 (YOU): a Linux server

Use whatever you find: Oracle Cloud Always Free, a student-credit VM, a spare PC at home.
Requirements:

- Ubuntu 22.04/24.04 (or any Linux), **4 GB RAM or more**, 20 GB disk. ARM or x86 both work (all images are multi-arch).
- Ports **80 and 443** open to the internet (on Oracle also add them in the VCN *Security List*, not only the OS firewall).
- Docker + the compose plugin: `curl -fsSL https://get.docker.com | sudo sh`, then `sudo usermod -aG docker $USER` and log in again.

**Cost safety:** on any cloud, set a budget alert first (a few dollars), and never press "Upgrade" on a free tier.

## Step 3 (YOU): a free name

1. Sign in at duckdns.org (with GitHub/Google), create a name such as `mycanteen`, point it at the server's public IP.
2. Your address is `mycanteen.duckdns.org`. (Browsers only trust the HTTPS certificate for a real name, not a bare IP.)

## Step 4: first start by hand (proves the server works before involving Jenkins)

```
git clone https://github.com/<you>/<repo>.git && cd <repo>
cp .env.example .env
nano .env           # set SITE_ADDRESS=mycanteen.duckdns.org and every secret (see below)
docker compose -f docker-compose.prod.yml up -d --build   # first build takes ~10 minutes
docker compose -f docker-compose.prod.yml ps               # wait until services say "healthy"
bash deploy/smoke.sh https://mycanteen.duckdns.org              # prints "SMOKE PASSED"
```

Then open `https://mycanteen.duckdns.org/owner` to open a shop, and `/admin` for the platform admin.

**Secrets** (generate each with `openssl rand -hex 32`): `JWT_SECRET`, `POSTGRES_PASSWORD`, `ADMIN_PASSWORD`.
The defaults used on a laptop (`change-me-admin`, `dev-only-secret…`, `dm`/`dm`) are public knowledge, so the production
compose file has none and will not start without your values.
`OWNER_EMAIL`/`OWNER_PASSWORD` can stay empty; owners sign up themselves.

## Step 5: Jenkins (push to GitHub, app updates itself)

Jenkins on the same server:

1. Install Java 21 and Jenkins (see jenkins.io/doc/book/installing/linux). Jenkins uses port 8080; keep it closed to the
   internet and reach it through an SSH tunnel (`ssh -L 8080:localhost:8080 user@server`), or protect it with a strong admin password.
2. `sudo usermod -aG docker jenkins && sudo systemctl restart jenkins`
3. Install the plugins **Docker Pipeline** and **Git**. Under *Credentials* add a **Secret file** with id `dm-env`, uploading your filled-in `.env`.
4. *New Item > Pipeline > Pipeline script from SCM*, Git, your repo URL, branch `main`, script path `Jenkinsfile`.
   (A private repo needs a GitHub token credential.)
5. Trigger: *Poll SCM* `H/2 * * * *` is the simplest (no inbound webhook needed). A GitHub webhook to `http://<server>:8080/github-webhook/` is faster but requires Jenkins to be public.

From then on: `git push` → Jenkins tests, rebuilds the containers, restarts them and runs `deploy/smoke.sh`.
Data (shops, orders, wallets) lives in Docker volumes and survives redeploys.

## Daily operations

```
docker compose -f docker-compose.prod.yml logs -f order-service     # look at one service
docker compose -f docker-compose.prod.yml restart order-service
docker compose -f docker-compose.prod.yml down                       # stop (keeps data)
docker compose -f docker-compose.prod.yml down -v                    # stop AND DELETE all data
docker exec dm-postgres pg_dumpall -U dm > backup.sql                # backup
```

## Good to know

- **Money is fake.** The wallet top-up is a demo button anyone can press. Do not use real payments, and do not
  advertise it as a real shop until a payment provider replaces `POST /wallet/topup`.
- Anyone can sign up as a shop owner (by design); admin can suspend a shop at `/admin`.
- One server, one Postgres, one Kafka broker: a good demo/pilot setup, not high availability.
- QR codes encode the address you opened the dashboard on, so open `https://mycanteen.duckdns.org/owner` (not localhost) before printing table cards.
