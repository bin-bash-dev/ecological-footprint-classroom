import fs from 'node:fs/promises';
import path from 'node:path';
import crypto from 'node:crypto';

const REPO = 'bin-bash-dev/ecological-footprint';
const BRANCH = 'main';
const PROXY = 'https://gh-proxy.com/';
const DEST = path.resolve('app/src/main/assets/calculator');
const args = process.argv.slice(2);
const pinnedIndex = args.indexOf('--commit');
const pinned = pinnedIndex >= 0 ? args[pinnedIndex + 1] : null;
const shaPattern = /^[0-9a-f]{40}$/;
const maxBytes = 24 * 1024 * 1024;

async function fetchBuffer(url) {
  let lastError;
  for (let attempt = 1; attempt <= 4; attempt += 1) {
    try {
      const response = await fetch(url, { headers: { 'User-Agent': 'eco-footprint-classroom-vendor' } });
      if (!response.ok) throw new Error(`HTTP ${response.status} for ${url}`);
      const bytes = Buffer.from(await response.arrayBuffer());
      if (bytes.length > maxBytes) throw new Error(`response too large: ${bytes.length}`);
      return bytes;
    } catch (error) {
      lastError = error;
      if (attempt < 4) await new Promise((resolve) => setTimeout(resolve, attempt * 600));
    }
  }
  throw lastError;
}

function gitBlobSha(bytes) {
  return crypto.createHash('sha1').update(`blob ${bytes.length}\0`).update(bytes).digest('hex');
}

function isRuntimePath(repoPath) {
  if (!repoPath.startsWith('calculator/')) return false;
  const rel = repoPath.slice('calculator/'.length);
  if (!rel || rel.includes('\\')) return false;
  if (rel === 'index.html' || rel === 'styles.css') return true;
  if (rel.startsWith('src/') || rel.startsWith('assets/')) return true;
  return !rel.includes('/') && /\.(css|js|html)$/.test(rel);
}

let commitSha = pinned;
let commitMessage = '';
if (!commitSha) {
  const commits = JSON.parse((await fetchBuffer(`${PROXY}https://api.github.com/repos/${REPO}/commits?sha=${BRANCH}&per_page=1`)).toString('utf8'));
  if (!Array.isArray(commits) || !commits[0]) throw new Error('upstream commit list is empty');
  commitSha = commits[0].sha;
  commitMessage = commits[0].commit?.message ?? '';
}
if (!shaPattern.test(commitSha)) throw new Error(`invalid commit sha: ${commitSha}`);

const treeUrl = `${PROXY}https://api.github.com/repos/${REPO}/git/trees/${commitSha}?recursive=1`;
const tree = JSON.parse((await fetchBuffer(treeUrl)).toString('utf8'));
if (tree.truncated) throw new Error('GitHub tree is truncated; refusing partial snapshot');
if (!commitMessage) {
  const commitUrl = `${PROXY}https://api.github.com/repos/${REPO}/commits/${commitSha}`;
  const commit = JSON.parse((await fetchBuffer(commitUrl)).toString('utf8'));
  commitMessage = commit.commit?.message ?? '';
}
const files = (tree.tree ?? []).filter((entry) => entry.type === 'blob' && isRuntimePath(entry.path));
for (const required of ['calculator/index.html', 'calculator/styles.css', 'calculator/src/app.js', 'calculator/src/version.js']) {
  if (!files.some((entry) => entry.path === required)) throw new Error(`upstream snapshot lacks ${required}`);
}
await fs.mkdir(DEST, { recursive: true });
const manifest = { repo: REPO, branch: BRANCH, commit: commitSha, message: commitMessage.split('\n')[0], source: `https://github.com/${REPO}/tree/${commitSha}/calculator`, files: {} };
let cursor = 0;
let completed = 0;
async function worker() {
  while (true) {
    const index = cursor;
    cursor += 1;
    if (index >= files.length) return;
    const entry = files[index];
    const rel = entry.path.slice('calculator/'.length);
    const rawUrl = `${PROXY}https://raw.githubusercontent.com/${REPO}/${commitSha}/${entry.path.split('/').map(encodeURIComponent).join('/')}`;
    const bytes = await fetchBuffer(rawUrl);
    if (bytes.length !== entry.size) throw new Error(`size mismatch for ${entry.path}: ${bytes.length} != ${entry.size}`);
    if (gitBlobSha(bytes) !== entry.sha) throw new Error(`blob sha mismatch for ${entry.path}`);
    const target = path.join(DEST, ...rel.split('/'));
    await fs.mkdir(path.dirname(target), { recursive: true });
    await fs.writeFile(target, bytes);
    manifest.files[rel] = { sha: entry.sha, size: entry.size };
    completed += 1;
    if (completed % 10 === 0 || completed === files.length) process.stdout.write(`  ${completed}/${files.length} files\n`);
  }
}
console.log(`Vendoring ${REPO}@${commitSha} (${files.length} runtime files)`);
await Promise.all(Array.from({ length: 5 }, () => worker()));
await fs.writeFile(path.join(DEST, 'upstream.json'), JSON.stringify(manifest, null, 2) + '\n');
console.log(`Done: ${files.length} files, commit ${commitSha}`);