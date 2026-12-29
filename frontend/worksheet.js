// 第一版只描述操作顺序。数量是否足够、失败后留下什么，由同一份 Java 程序回答。
export function worksheet(buy, make, cost) {
  return [
    'material add WOOD-BOARD RAW', 'material add SHELF PRODUCT',
    'stock WOOD-BOARD', 'stock SHELF',
    `purchase create P-100 WOOD-BOARD ${buy}`, 'purchase show P-100',
    'purchase receive P-100', 'purchase show P-100',
    `production create T-10 SHELF WOOD-BOARD ${make} ${cost}`, 'production show T-10',
    'production complete T-10', 'production show T-10',
    'stock WOOD-BOARD', 'stock SHELF'
  ].join('\n') + '\n'
}

if (typeof document !== 'undefined') {
  const form = document.querySelector('form')
  const output = document.querySelector('pre')
  const download = document.querySelector('a[download]')
  function render() {
    if (!form.checkValidity()) {
      output.textContent = '请填写 1 到 2147483647 之间的整数。'
      download.removeAttribute('href')
      return
    }
    const { buy, make, cost } = form.elements
    output.textContent = worksheet(buy.valueAsNumber, make.valueAsNumber, cost.valueAsNumber)
    download.href = 'data:text/plain;charset=utf-8,' + encodeURIComponent(output.textContent)
  }
  form.addEventListener('input', render)
  render()
}
