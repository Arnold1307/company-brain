type OwnerListProps = {
  owners?: string[]
  prefix?: string
  className?: string
}

export default function OwnerList({ owners = [], prefix = 'Verantwortlich: ', className }: OwnerListProps) {
  if (!owners || owners.length === 0) return null
  return (
    <span className={className ? `owner-list ${className}` : 'owner-list'}>
      {prefix}{owners.join(', ')}
    </span>
  )
}
