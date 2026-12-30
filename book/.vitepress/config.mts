import { defineConfig, type DefaultTheme } from 'vitepress'
import { copyFile, mkdir } from 'node:fs/promises'
import { dirname, join } from 'node:path'

function eraItem(
  code: string,
  folder: string,
  title: string,
  tag: string
): DefaultTheme.SidebarItem {
  const base = `/01-系统演化/${folder}`
  return {
    text: `${code} · ${title} (${tag})`,
    collapsed: true,
    items: [
      { text: '章节正文与读码路线', link: `${base}/README` },
      { text: '架构变更设计 (Change Design)', link: `${base}/CHANGE-DESIGN` },
      { text: '思考与动手练习', link: `${base}/EXERCISES` },
      { text: '练习参考解析', link: `${base}/SOLUTIONS` },
      { text: '代码阅读审查', link: `${base}/REVIEW` }
    ]
  }
}

const frontend = [
  { text: '前端演化导读', link: '/03-前端演化/README' },
  { text: 'F01 · 命令工作单', link: '/03-前端演化/01-命令工作单' },
  { text: 'F02 · 单步请求', link: '/03-前端演化/02-单步请求' },
  { text: 'F03 · 库存看板', link: '/03-前端演化/03-库存看板' },
  { text: 'F04 · 单据与权限', link: '/03-前端演化/04-单据与权限' },
  { text: 'F05 · 操作记录', link: '/03-前端演化/05-操作记录' }
]

const practice = [
  { text: '01 · 谁能改库存？', link: '/02-架构思考与附录/05-库存模块边界实战' },
  { text: '02 · 安全库存与预留', link: '/02-架构思考与附录/06-安全库存与预留' },
  { text: '03 · 查询与变更', link: '/02-架构思考与附录/07-查询与变更' },
  { text: '04 · 多仓库与调拨', link: '/02-架构思考与附录/08-多仓库与调拨' },
  { text: '05 · 业务模块依赖图', link: '/02-架构思考与附录/09-业务模块依赖图' }
]

export default defineConfig({
  lang: 'zh-CN',
  title: 'FactoryOS 架构演进',
  description: '在 AI 时代重审 Java 与软件架构：以同一份源码的 13 次真实演化回答技术为何被复杂度逼出',
  base: process.env.VITEPRESS_BASE || '/FactoryOS/',
  cleanUrls: false,
  lastUpdated: true,

  // Plain Markdown links to TXT and JSON files aren't bundled by VitePress.
  async buildEnd({ srcDir, outDir }) {
    for (const example of [
      '01-系统演化/E03-持久化/examples/restart-input.txt',
      '01-系统演化/E03-持久化/examples/restart-output.txt',
      '01-系统演化/E04-网络/examples/normal-request.json',
      '01-系统演化/E04-网络/examples/failure-request.json'
    ]) {
      const output = join(outDir, example)
      await mkdir(dirname(output), { recursive: true })
      await copyFile(join(srcDir, example), output)
    }
  },

  markdown: {
    lineNumbers: true,
    config(md) {
      const defaultFence = md.renderer.rules.fence!
      md.renderer.rules.fence = (tokens, idx, options, env, self) => {
        const token = tokens[idx]
        if (token.info.trim() === 'mermaid') {
          const encoded = encodeURIComponent(token.content)
          return `<MermaidDiagram code="${encoded}" />`
        }
        return defaultFence(tokens, idx, options, env, self)
      }
    }
  },

  themeConfig: {
    siteTitle: 'FactoryOS · 十三次演化',

    nav: [
      { text: '首页', link: '/' },
      { text: '序言与导读', link: '/00-阅读指南' },
      {
        text: '系统演化主线',
        items: [
          { text: '第一幕：从过程到工程基线 (E00–E02)', link: '/01-系统演化/E00-命令行工厂/README' },
          { text: '第二幕：跨越进程与网络边界 (E03–E05)', link: '/01-系统演化/E03-持久化/README' },
          { text: '第三幕：业务、可靠性与性能 (E06–E08)', link: '/01-系统演化/E06-业务模型/README' },
          { text: '第四幕：解耦、治理与架构边界 (E09–E12)', link: '/01-系统演化/E09-事件/README' }
        ]
      },
      { text: '架构实战', items: practice },
      { text: '前端演化', items: [
        { text: '打开工作台回放', link: 'https://normanship.github.io/FactoryOS/workshop/' },
        ...frontend
      ] },
      {
        text: '架构思考与附录',
        items: [
          { text: '代码品味与建模原则', link: '/02-架构思考与附录/01-代码品味与建模原则' },
          { text: '十三时代演进全景与技术准入', link: '/02-架构思考与附录/02-十三时代演进全景与技术准入' },
          { text: '版本演进与验证基线', link: '/02-架构思考与附录/03-版本演进与验证基线' },
          { text: '治理与隔离实验运维指南', link: '/02-架构思考与附录/04-治理与隔离实验运维' }
        ]
      }
    ],

    sidebar: [
      {
        text: '开篇导读',
        items: [
          { text: '序言与阅读指南', link: '/00-阅读指南' }
        ]
      },
      {
        text: '第一幕：从过程到工程基线',
        collapsed: false,
        items: [
          eraItem('E00', 'E00-命令行工厂', '命令行工厂', 'era-00'),
          eraItem('E01', 'E01-对象职责', '对象职责', 'era-01'),
          eraItem('E02', 'E02-工程化', '工程化', 'era-02')
        ]
      },
      {
        text: '第二幕：跨越进程与网络边界',
        collapsed: false,
        items: [
          eraItem('E03', 'E03-持久化', '持久化', 'era-03'),
          eraItem('E04', 'E04-网络', '网络与协议', 'era-04'),
          eraItem('E05', 'E05-框架', '框架装配', 'era-05')
        ]
      },
      {
        text: '第三幕：业务深度、可靠性与性能',
        collapsed: false,
        items: [
          eraItem('E06', 'E06-业务模型', '受控业务模型', 'era-06'),
          eraItem('E07', 'E07-可靠性', '事务、并发与幂等', 'era-07'),
          eraItem('E08', 'E08-性能', '实测与有界分页', 'era-08')
        ]
      },
      {
        text: '第四幕：解耦、治理与架构边界',
        collapsed: false,
        items: [
          eraItem('E09', 'E09-事件', 'Outbox 事件与收件', 'era-09'),
          eraItem('E10', 'E10-治理', '身份、审计与恢复', 'era-10'),
          eraItem('E11', 'E11-模块化', '模块化与数据所有权', 'era-11'),
          eraItem('E12', 'E12-分布式实验', '独立进程分布式实验', 'era-12')
        ]
      },
      { text: '架构实战 · 主线续篇', collapsed: false, items: practice },
      { text: '前端演化 · 工厂工作台', collapsed: false, items: frontend },
      {
        text: '架构思考与工程附录',
        collapsed: false,
        items: [
          { text: '代码品味与建模原则', link: '/02-架构思考与附录/01-代码品味与建模原则' },
          { text: '十三时代演进全景与技术准入', link: '/02-架构思考与附录/02-十三时代演进全景与技术准入' },
          { text: '版本演进与验证基线', link: '/02-架构思考与附录/03-版本演进与验证基线' },
          { text: '治理与隔离实验运维指南', link: '/02-架构思考与附录/04-治理与隔离实验运维' }
        ]
      }
    ],

    socialLinks: [
      { icon: 'github', link: 'https://github.com/NormanShip/FactoryOS' }
    ],

    search: {
      provider: 'local',
      options: {
        translations: {
          button: { buttonText: '搜索章节与概念', buttonAriaLabel: '搜索章节与概念' },
          modal: {
            noResultsText: '未找到相关内容',
            resetButtonTitle: '清除查询条件',
            footer: { selectText: '选择', navigateText: '切换', closeText: '关闭' }
          }
        }
      }
    },

    outline: {
      level: [2, 3],
      label: '本章目录'
    },

    docFooter: {
      prev: '上一篇',
      next: '下一篇'
    },

    lastUpdated: {
      text: '最后更新于'
    },

    returnToTopLabel: '回到顶部',
    sidebarMenuLabel: '全书目录',
    darkModeSwitchLabel: '外观主题',

    editLink: {
      pattern: 'https://github.com/NormanShip/FactoryOS/edit/main/book/:path',
      text: '在 GitHub 上查看或改进此页'
    },

    footer: {
      message: '文稿采用 CC BY 4.0 许可协议 · 配套 Java 与前端源码采用 MIT License',
      copyright: 'Copyright © 2026 NormanShip'
    }
  }
})
