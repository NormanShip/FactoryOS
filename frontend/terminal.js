import { command } from './src/http.js'

const form = document.querySelector('form')
const output = document.querySelector('pre')
const submit = form.querySelector('button')
form.addEventListener('submit', async event => {
  event.preventDefault()
  if (submit.disabled) return
  const text = form.elements.line.value.trim()
  if (!text) return
  submit.disabled = true
  output.textContent = '正在提交…'
  try {
    output.textContent = text + '\n' + await command(text)
  } catch (error) {
    output.textContent = text + '\n' + error.code + '　' + error.message
  } finally {
    submit.disabled = false
  }
})
