import stable from './changelog.json' with { type: 'json' };
import betas from './beta-changelog.json' with { type: 'json' };
import { compareVersions, versionParts } from './protocol.mjs';

const BETA = 'beta';
const SEPARATOR = '.';
const coreOf = version => versionParts(version).core.join(SEPARATOR);
const known = new Set(stable.releases.map(release => release.version));
const additions = betas.filter(entry => !known.has(entry.version)).map(entry => ({ ...entry, channel: BETA }));

export const changelogData = {
  ...stable,
  releases: [...stable.releases, ...additions].sort((a, b) => compareVersions(b.version, a.version)),
};

// Stable notes cover the entire series. A beta upgrade needs only the remaining changes.
function stableRemainder(release, covered) {
  const sections = {};
  for (const [category, entries] of Object.entries(release.sections)) {
    const remaining = entries.filter(item => !covered.has(item.en));
    if (remaining.length) sections[category] = remaining;
  }
  const { summary, ...metadata } = release;
  return { ...metadata, sections };
}

export function rangeReleases(releases, start, end) {
  const startCore = coreOf(start);
  const split = startCore !== start;
  const covered = new Set();
  const complete = new Set();
  const result = [];
  for (const release of releases) {
    const { version } = release;
    if (end && compareVersions(version, end) > 0) continue;
    const core = coreOf(version);
    if (version !== core && split && core === startCore) {
      for (const entry of Object.values(release.sections).flat()) covered.add(entry.en);
    }
    if (compareVersions(version, start) <= 0) continue;
    if (version === core && core !== startCore) complete.add(core);
    if (version !== core && complete.has(core)) continue;
    result.push(release);
  }
  return result.map(release => split && release.version === startCore
    ? stableRemainder(release, covered)
    : release);
}
