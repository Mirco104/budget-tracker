import { PageHeader } from '../../components/ui/PageHeader'

/** Section 28: a page of the area Vermögen that a later work package fills. */
export function WealthPlaceholder({ title, text }: { title: string; text: string }) {
  return (
    <section>
      <PageHeader title={title} />
      <div className="card empty">
        <p>{text}</p>
      </div>
    </section>
  )
}
