import assert from 'node:assert/strict'
import { spawnSync } from 'node:child_process'
import { mkdtempSync, readFileSync, rmSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { test } from 'node:test'
import { decisionTree } from './decision-tree.mjs'

const command = process.env.JAVA_INDICATORS === '1'
  ? ['java', '-cp', 'target/classes:target/quarkus-app/lib/main/*:target/quarkus-app/lib/boot/*',
     'com.tradeswift.forecast.LearningClassifier']
  : ['build/learning-classifier']

for (const name of ['binary', 'iris']) {
  test('classification and second tree match Python for ' + name, t => {
    const output = mkdtempSync(join(tmpdir(), 'ts-classifier-'))
    t.after(() => rmSync(output, {recursive:true, force:true}))
    const base = 'tests/fixtures/learning-classifier/' + name
    const result = spawnSync(command[0], [...command.slice(1), base + '.csv', output], {
      env: {...process.env, OMP_NUM_THREADS: '1'}, encoding:'utf8'
    })
    assert.equal(result.status, 0, result.stderr)
    const report = JSON.parse(result.stdout)
    const expected = JSON.parse(readFileSync(base + '.json'))
    for (const key of ['classes', 'predictions', 'accuracy', 'fold_scores']) assert.deepEqual(report[key], expected[key])
    for (const [key, values] of Object.entries(expected.tree)) assert.deepEqual(report.tree[key], values)
    const figure = decisionTree(report)
    const count = expected.tree.left_children.length
    assert.equal(figure.data.length, count)
    assert.equal(figure.data.at(-1).x.length, count)
    assert.equal(figure.data.filter(trace => trace.text[1].includes('missing')).length, (count - 1) / 2)
  })
}
