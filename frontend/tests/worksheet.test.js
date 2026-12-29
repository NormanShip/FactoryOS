import { readFileSync } from 'node:fs'
import assert from 'node:assert/strict'
import test from 'node:test'
import { worksheet } from '../worksheet.js'

test('默认工作单复用命令行黄金场景', () => {
  const fixture = readFileSync(new URL('../../fixtures/golden-input.txt', import.meta.url), 'utf8')
  const lines = fixture.split(/\r?\n/).filter(s => s && !s.startsWith('#'))
  assert.deepEqual(worksheet(100, 10, 2).trim().split('\n'), lines)
})
