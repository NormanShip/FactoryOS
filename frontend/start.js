// 一个本地进程同时提供界面和 API。教学样例只能开启在全新的内存工厂中。
import { spawnSync } from 'node:child_process'
import { readdirSync } from 'node:fs'

const windows = process.platform === 'win32'
function run(file, args, shell = false) {
  const result = spawnSync(file, args, { shell, stdio: 'inherit' })
  if (result.error) throw result.error
  if (result.status !== 0) process.exit(result.status ?? 1)
}
run(windows ? 'mvnw.cmd' : './mvnw', ['-B', '-ntp', '-DskipTests', 'package'], windows)
const jars = readdirSync('target').filter(file => /^factoryos-.*-web\.jar$/.test(file))
if (jars.length !== 1) throw new Error('请先执行 Maven clean，确保 target 下只有一个 Web JAR。')
run('java', ['-jar', 'target/' + jars[0], '--factoryos.store=memory', '--factoryos.sample=true',
  '--spring.web.resources.static-locations=file:./target/ui/'])
