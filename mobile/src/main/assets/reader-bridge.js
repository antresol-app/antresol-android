// Added by the app to the reader page when it serves it (ReaderWebPage). The page talks to
// `webkit.messageHandlers.vault`, as it does on Apple devices; here the messages go down a message port
// that the app hands to this window alone once the page has loaded. No object of the app is exposed to
// the page or to the frames a book's chapters are shown in.
(() => {
  let port = null
  const waiting = []
  window.webkit = {
    messageHandlers: {
      vault: {
        postMessage(message) {
          const text = JSON.stringify(message)
          if (port) port.postMessage(text)
          else waiting.push(text)
        },
      },
    },
  }
  window.addEventListener('message', (event) => {
    // only the app: a message of a frame or of this page has a source
    if (port || event.source || event.data !== 'antresol-reader-port' || !event.ports[0]) return
    port = event.ports[0]
    for (const text of waiting.splice(0)) port.postMessage(text)
  })
  // The EPUB reader groups with these two, which a WebView older than Chrome 117 does not have.
  const groupBy = (items, key, add) => {
    let index = 0
    for (const item of items) add(key(item, index++), item)
  }
  Object.groupBy ??= (items, key) => {
    const groups = Object.create(null)
    groupBy(items, key, (name, item) => (groups[name] ??= []).push(item))
    return groups
  }
  Map.groupBy ??= (items, key) => {
    const groups = new Map()
    groupBy(items, key, (name, item) => (groups.has(name) ? groups.get(name).push(item) : groups.set(name, [item])))
    return groups
  }
})()
