import './InboxPreviewItem.css';

interface Props {
  title: string;
  summary: string;
  time: string;
  unread?: boolean;
  onClick?: () => void;
}

export default function InboxPreviewItem({ title, summary, time, unread, onClick }: Props) {
  const content = (
    <>
      <span className="sm-inbox-preview-heading">
        {unread && <span className="sm-inbox-unread-dot" aria-label="未读" role="img" />}
        <span className="sm-inbox-preview-title" title={title}>
          {title}
        </span>
        <time dateTime={time.replace(' ', 'T')} title={time.replace('T', ' ')}>
          {time.slice(0, 16).replace('T', ' ')}
        </time>
      </span>
      <span className="sm-inbox-preview-summary" title={summary}>
        {summary}
      </span>
    </>
  );
  return onClick ? (
    <button type="button" className="sm-inbox-preview-item" onClick={onClick}>
      {content}
    </button>
  ) : (
    <article className="sm-inbox-preview-item">{content}</article>
  );
}
