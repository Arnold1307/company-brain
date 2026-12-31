export type DiffLine = { type: 'added' | 'deleted' | 'unchanged'; line: string }

export function computeLineDiff(original: string, updated: string): DiffLine[] {
  if (!original) {
    return updated.split('\n').map((line) => ({ type: 'added', line }))
  }
  const a = original.split('\n')
  const b = updated.split('\n')
  const m = a.length
  const n = b.length

  const dp: number[][] = Array.from({ length: m + 1 }, () => new Array(n + 1).fill(0))
  for (let i = 0; i < m; i++) {
    for (let j = 0; j < n; j++) {
      if (a[i] === b[j]) {
        dp[i + 1][j + 1] = dp[i][j] + 1
      } else {
        dp[i + 1][j + 1] = Math.max(dp[i + 1][j], dp[i][j + 1])
      }
    }
  }

  const result: DiffLine[] = []
  let i = m
  let j = n
  while (i > 0 || j > 0) {
    if (i > 0 && j > 0 && a[i - 1] === b[j - 1]) {
      result.push({ type: 'unchanged', line: a[i - 1] })
      i--
      j--
    } else if (j > 0 && (i === 0 || dp[i][j - 1] >= dp[i - 1][j])) {
      result.push({ type: 'added', line: b[j - 1] })
      j--
    } else if (i > 0 && (j === 0 || dp[i][j - 1] < dp[i - 1][j])) {
      result.push({ type: 'deleted', line: a[i - 1] })
      i--
    }
  }
  return result.reverse()
}

export function formatLineDiff(original: string, updated: string): string {
  const diff = computeLineDiff(original, updated)
  return diff.map((d) => {
    if (d.type === 'added') return `+ ${d.line}`
    if (d.type === 'deleted') return `- ${d.line}`
    return `  ${d.line}`
  }).join('\n')
}
