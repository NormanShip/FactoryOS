// 使用独立内存工厂，测试永远不会向开发者当前连接的工厂写入数据。
import assert from 'node:assert/strict'
import { spawn } from 'node:child_process'
import { existsSync, readdirSync } from 'node:fs'
import { createServer } from 'node:net'
import { chromium } from 'playwright-core'

const executablePath = process.env.CHROME_BIN || ['/usr/bin/chromium','/usr/bin/google-chrome',
  '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome'].find(path => existsSync(path))
if (!executablePath) throw new Error('Set CHROME_BIN to an installed Chrome or Chromium executable')
const jars = readdirSync('target').filter(file => /^factoryos-.*-web\.jar$/.test(file))
assert.equal(jars.length,1,'Build the Spring Boot Web JAR first')
const port = await new Promise((resolve, reject) => {
  const server = createServer()
  server.on('error',reject).listen(0,'127.0.0.1',() => {
    const value = server.address().port
    server.close(() => resolve(value))
  })
})
const host = 'http://127.0.0.1:' + port
const boot = spawn('java', ['-jar','target/'+jars[0], '--server.port='+port,
  '--factoryos.store=memory','--factoryos.sample=true','--spring.web.resources.static-locations=file:./target/ui/'],
  { stdio: ['ignore','pipe','inherit'] })
let browser
try {
  await new Promise((resolve,reject) => {
    const timer = setTimeout(() => reject(new Error('Spring Boot startup timeout')),45000)
    function finish(callback) { clearTimeout(timer); callback() }
    boot.on('exit', () => finish(() => reject(new Error('Boot did not start'))))
    boot.on('error', e => finish(() => reject(e)))
    let log = ''
    boot.stdout.on('data', chunk => {
      log += chunk
      if (log.includes('FactoryOS Boot listening on ' + host)) finish(resolve)
    })
  })
  browser = await chromium.launch({ executablePath, headless:true })
  const errors = []
  const page = await browser.newPage({ viewport:{ width:1366, height:960 } })
  page.setDefaultTimeout(8000)
  page.on('pageerror', error => errors.push(error.message))
  const byName = (scope,name) => scope.getByRole('button', { name, exact:true })
  const navigate = name => page.getByRole('link',{name,exact:true}).click()
  const modal = page.getByRole('dialog')
  const input = name => modal.locator('[name='+name+']')
  const row = id => page.locator('tbody tr').filter({ hasText:id })
  async function submit(text, status = 200) {
    const waiting = page.waitForResponse(r => r.url() === host+'/commands')
    await modal.locator('button[type=submit],.submit .primary').first().click()
    const reply = await waiting
    assert.equal(reply.status(),status)
    assert.deepEqual(reply.request().postDataJSON(),{ command:text })
    if (status===200) {
      await modal.waitFor({state:'detached'})
      await page.locator('.buttons .btn:not(:disabled)').first().waitFor()
    } else {
      await modal.getByRole('alert').waitFor()
    }
  }
  async function perform(id, label, text) {
    await byName(row(id),label).click()
    await submit(text)
  }
  async function create(label, id) {
    await byName(page,label).click()
    await input('id').fill(id)
  }
  await page.goto(host)
  await row('WOOD-BOARD').waitFor()
  assert.equal(await page.locator('.depot').count(),3)
  await create('新建仓库','NORTH')
  await submit('warehouse add NORTH')
  await create('新增物料','ply')
  await submit('material add PLY RAW')
  await navigate('采购订单')
  await create('新建采购单','BUY-01')
  await input('code').selectOption('PLY')
  await input('pieces').fill('100')
  await submit('purchase create BUY-01 PLY 100 controlled at MAIN')
  await perform('BUY-01','批准','purchase approve BUY-01')
  await perform('BUY-01','收货','purchase receive BUY-01')
  await navigate('库存总览')
  await byName(page,'查看 PLY 明细').click()
  await byName(modal,'设置下限').first().click()
  await input('pieces').fill('10')
  await submit('stock safety PLY 10 at MAIN')
  await navigate('库存调拨')
  await create('新建调拨单','MOVE')
  await input('code').selectOption('PLY')
  await input('to').selectOption('NORTH')
  await input('pieces').fill('91')
  await submit('transfer post MOVE PLY MAIN NORTH 91',409)
  assert.match(await modal.innerText(),/INSUFFICIENT_STOCK/)
  await input('pieces').fill('20')
  await submit('transfer post MOVE PLY MAIN NORTH 20')
  await navigate('生产任务')
  await create('新建生产任务','JOB-01')
  await input('code').selectOption('PLY')
  await input('product').selectOption('SHELF')
  await input('warehouse').selectOption('NORTH')
  await input('pieces').fill('10')
  await input('perProduct').fill('2')
  await submit('production create JOB-01 SHELF PLY 10 2 controlled at NORTH')
  for (const [label,action] of [['批准','approve'],['预留','reserve'],['释放','release'],['预留','reserve'],
    ['领料','issue'],['质检不通过','quality'],['返工','rework'],['质检通过','quality'],['完工','complete']]) {
    const result = action === 'quality' ? label.includes('不') ? ' FAIL' : ' PASS' : ''
    await perform('JOB-01',label,'production '+action+' JOB-01'+result)
  }
  await navigate('操作记录')
  await page.getByText('INSUFFICIENT_STOCK',{exact:true}).waitFor()
  await navigate('生产任务')
  await page.reload()
  await row('JOB-01').getByText('已完工').waitFor()
  await navigate('库存总览')
  await page.getByLabel('仓库筛选').selectOption('NORTH')
  assert.equal(await row('SHELF').locator('.num').first().innerText(),'10')
  assert.equal(await row('PLY').locator('.num').first().innerText(),'0')
  await page.setViewportSize({width:375,height:850})
  await page.getByTitle('深色模式').click()
  for (const name of ['库存总览','采购订单','生产任务','库存调拨','操作记录']) {
    await navigate(name)
    await page.getByRole('heading',{name,exact:true}).waitFor()
    assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth))
  }
  // 两个早期页面仍和当前产物一起发行。
  await page.goto(host+'/worksheet.html')
  await page.locator('[name=make]').fill('51')
  assert.match(await page.locator('pre').first().innerText(),/SHELF WOOD-BOARD 51 2/)
  await page.goto(host+'/terminal.html')
  await page.locator('[name=line]').fill('stock PLY')
  await byName(page,'执行命令').click()
  await page.getByText('STOCK PLY 80',{exact:false}).waitFor()

  // 只对下面这段注入传输故障，验证浏览器状态。真实治理契约另由 GovernedHttpIT 检查。
  const workshop = await (await page.request.get(host+'/workbench')).json()
  let role = 'VIEWER'
  const testToken = 'simulated-for-client-test'
  await page.route('**/workbench', route => {
    if (route.request().headers().authorization !== 'Bearer '+testToken) {
      return route.fulfill({status:401,json:{code:'UNAUTHENTICATED',message:'unauthenticated'}})
    }
    return route.fulfill({json:{ ...workshop,mode:'governed-mysql',role,sample:false }})
  })
  const attempts = []
  await page.route('**/commands',route => {
    const req = route.request()
    attempts.push([req.headers()['idempotency-key'],req.postData()])
    if (attempts.length===1) return route.abort('failed')
    return route.fulfill({json:{result:'OK warehouse SITE',code:null,message:null}})
  })
  const login = async () => {
    await page.getByLabel('访问令牌').fill(testToken)
    await byName(page,'连接工厂').click()
    await page.locator('.stock-table').waitFor()
  }
  await page.goto(host)
  await login()
  assert.equal(await page.locator('.buttons .primary').count(),0)
  await page.locator('.account summary').click()
  await byName(page,'退出当前身份').click()
  role = 'MANAGER'
  await login()
  await create('新建仓库','SITE')
  await byName(modal,'新建仓库').click()
  await byName(modal,'原键重试').click()
  await modal.waitFor({state:'detached'})
  assert.equal(attempts.length,2)
  assert.ok(attempts[0][0])
  assert.deepEqual(attempts[0],attempts[1])
  assert.equal(await page.evaluate(() => localStorage.length+sessionStorage.length),0)
  assert.ok(!page.url().includes(testToken))
  await page.route('**/history?*', route => {
    const url = new URL(route.request().url())
    const first = url.searchParams.get('after') === '0'
    const sequence = first ? '9007199254740993' : '9007199254740995'
    return route.fulfill({json:{ entries:[{sequence,kind:'MATERIAL_ADD',command:'material add WOOD RAW'}],
      nextAfter:first?sequence:null }})
  })
  await navigate('操作记录')
  await page.getByText('9007199254740993').waitFor()
  await byName(page,'下一页').click()
  await page.getByText('9007199254740995').waitFor()
  await byName(page,'上一页').click()
  await page.getByText('9007199254740993').waitFor()
  console.log('PASS early clients and isolated browser simulation · role, lost response, retry and BIGINT cursor')
  assert.deepEqual(errors,[])
  console.log('PASS browser → Boot · purchase, safety, transfer refusal, reservation, rework, completion, reload and mobile')
} finally {
  boot.kill()
  await browser?.close()
}
