// Prints the changelog of this version. Fails when the changelog or the given tag does not match it.
const fs = require('fs');
const path = require('path');

const root = path.join(__dirname, '..');
const { version } = require('../package.json');

function releaseNotes(tag = `v${version}`) {
  if (tag !== `v${version}`) throw new Error(`The tag is ${tag}, but package.json has ${version}.`);
  const sections = fs.readFileSync(path.join(root, 'CHANGELOG.md'), 'utf8').split(/^## /m);
  const section = sections.find((s) => s.split(/\s/)[0] === version);
  const notes = section?.slice(section.indexOf('\n')).trim();
  if (!notes) throw new Error(`CHANGELOG.md has nothing about ${version}.`);
  return notes;
}

module.exports = releaseNotes;
if (require.main === module) console.log(releaseNotes(process.argv[2]));
