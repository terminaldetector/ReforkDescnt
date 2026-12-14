import fs from 'node:fs'
const root = new URL('.', import.meta.url),
  seen = new Set()
function pack(url) {
  if (seen.has(url.href)) return ''
  seen.add(url.href)
  let src = fs.readFileSync(url, 'utf8'),
    head = ''
  src = src.replace(/^import\s+\{[^}]*\}\s+from\s+['"]([^'"]+)['"];?\s*$/gm, (_, path) => {
    head += pack(new URL(path, url))
    return ''
  })
  return head + '\n// ' + url.href.slice(root.href.length) + '\n' + src.replace(/^export /gm, '') + '\n'
}
const output = process.argv[2] || '../build'
fs.mkdirSync(output, { recursive: true })
const html = fs
  .readFileSync(new URL('index.html', root), 'utf8')
  .replace(
    /<script type="module".*?<\/script>/,
    () => '<script type="module">' + pack(new URL('./sandbox/main.js', root)) + '</script>',
  )
fs.writeFileSync(output + '/Vektor.html', html)
fs.copyFileSync(new URL('serve.py', root), output + '/serve.py')
