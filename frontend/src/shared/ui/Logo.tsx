type Props = { variant?: 'light' | 'dark'; className?: string }

export default function Logo({ variant = 'light', className }: Props) {
  const source = variant === 'dark' ? '/brand/logo-mark-dark.svg' : '/brand/logo-mark.svg'
  return <img className={className} src={source} width="34" height="34" alt="Open Brain" />
}
