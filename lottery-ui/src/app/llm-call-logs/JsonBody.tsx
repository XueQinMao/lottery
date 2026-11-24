import { Fragment, useMemo, useState } from "react";
import { Copy } from "@phosphor-icons/react";
import styles from "./call-logs.module.css";

const imageDataUrl = /^data:image\/(?:png|jpe?g|gif|webp|avif|bmp);base64,/i;
const imageFileUrl = /\.(?:png|jpe?g|gif|webp|avif|bmp)(?:[?#]|$)/i;
const webUrl = /^https?:\/\//i;

function findImages(payload: unknown): string[] {
  const images = new Set<string>();
  const pending = [payload];
  while (pending.length) {
    const value = pending.pop();
    if (typeof value === "string") {
      if (imageDataUrl.test(value) || (webUrl.test(value) && imageFileUrl.test(value))) {
        images.add(value);
      }
    } else if (Array.isArray(value)) {
      pending.push(...value.slice().reverse());
    } else if (value !== null && typeof value === "object") {
      const fields = value as Record<string, unknown>;
      const imageUrl = fields.image_url;
      const url = typeof imageUrl === "object" && imageUrl !== null && "url" in imageUrl
        ? imageUrl.url : imageUrl;
      if (typeof url === "string" && webUrl.test(url)) images.add(url);
      if (typeof fields.b64_json === "string" && fields.b64_json.length > 0) {
        const data = fields.b64_json;
        const type = data.startsWith("/9j/") ? "jpeg" : data.startsWith("UklGR") ? "webp" : "png";
        images.add("data:image/" + type + ";base64," + data);
      }
      pending.push(...Object.values(fields).reverse());
    }
  }
  return Array.from(images);
}

function formatJson(body: string) {
  let payload: unknown;
  try {
    payload = JSON.parse(body);
  } catch {
    return null;
  }

  // Keep the original JSON literals, including integers outside JavaScript's safe range.
  const tokens = body.match(/"[^"\\]*(?:\\[\s\S][^"\\]*)*"|[{}\[\]:,]|[^\s{}\[\]:,"]+/g) ?? [];
  let depth = 0;
  const lines = tokens.map((token, index) => {
    const previous = tokens[index - 1];
    const next = tokens[index + 1];
    const closing = token === "}" || token === "]";
    if (closing) depth--;
    const empty = (previous === "{" && token === "}") || (previous === "[" && token === "]");
    const lineBreak = index > 0 && !empty && (closing || previous === "{" || previous === "[" || previous === ",");
    const prefix = lineBreak ? "\n" + "  ".repeat(depth) : previous === ":" ? " " : "";
    if (token === "{" || token === "[") depth++;
    const tone = token.startsWith('"') ? (next === ":" ? "key" : "string")
      : /^[-\d]/.test(token) ? "number" : /^(true|false|null)$/.test(token) ? "literal" : null;
    return { token, prefix, tone };
  });
  return { lines, images: findImages(payload) };
}

function ImagePreview({ src, label }: { src: string; label: string }) {
  const [failed, setFailed] = useState(false);
  return failed ? (
    <p className={styles.emptyBody}>图片加载失败</p>
  ) : (
    // The stored image can be an inline data URL or a provider URL.
    // eslint-disable-next-line @next/next/no-img-element
    <img className={styles.previewImage} src={src} alt={label} loading="lazy"
      referrerPolicy="no-referrer" onError={() => setFailed(true)} />
  );
}

export default function JsonBody({ label, body }: { label: string; body: string | null }) {
  const formatted = useMemo(() => body ? formatJson(body) : null, [body]);
  const images = formatted?.images ?? (body && imageDataUrl.test(body.trim()) ? [body.trim()] : []);
  const [copyStatus, setCopyStatus] = useState("");

  async function copy() {
    try {
      const text = formatted?.lines.map(({ prefix, token }) => prefix + token).join("") ?? body ?? "";
      await navigator.clipboard.writeText(text);
      setCopyStatus("已复制");
    } catch {
      setCopyStatus("复制失败");
    }
  }

  return (
    <section className={styles.bodyPanel}>
      <div className={styles.bodyHeading}>
        <h3>{label}</h3>
        {body && (
          <button className="ghost-btn" type="button" onClick={() => void copy()} aria-label={"复制" + label}>
            <Copy size={16} aria-hidden="true" />
            <span aria-live="polite">{copyStatus || "复制"}</span>
          </button>
        )}
      </div>
      {images.length > 0 && (
        <div className={styles.imagePreviews}>
          {images.map((src, index) => <ImagePreview key={index} src={src} label={label + "图片 " + (index + 1)} />)}
        </div>
      )}
      {body ? (
        <pre className={styles.bodyContent} tabIndex={0} aria-label={label + (formatted ? " JSON" : "文本")}>
          <code>{formatted ? formatted.lines.map(({ token, prefix, tone }, index) => (
            <Fragment key={index}>
              {prefix}
              {tone ? <span className={styles[tone]}>{token}</span> : token}
            </Fragment>
          )) : body}</code>
        </pre>
      ) : <p className={styles.emptyBody}>无内容</p>}
    </section>
  );
}
