import { useState } from 'react'

type Props = { link: string; onClose: () => void }

export default function OneTimeLink({ link, onClose }: Props) {
  const [copied, setCopied] = useState(false)
  async function copy() {
    try {
      await navigator.clipboard.writeText(link)
      setCopied(true)
    } catch {
      setCopied(false)
    }
  }
  return <section aria-labelledby="one-time-link-title" className="one-time-link">
    <h2 id="one-time-link-title">Einmal-Link sicher weitergeben</h2>
    <p>Der Link wird nur jetzt angezeigt. Teile ihn direkt mit der eingeladenen Person.</p>
    <a href={link} className="one-time-link-value">{link}</a>
    <div><button className="button primary" type="button" onClick={() => void copy()}>Link kopieren</button>{copied && <span role="status">Link kopiert</span>}</div>
    <button className="button" type="button" onClick={onClose}>Schließen</button>
  </section>
}
