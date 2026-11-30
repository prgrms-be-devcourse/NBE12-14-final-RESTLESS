"use client";

import Link from "next/link";
import { usePathname } from "next/navigation";
import { useEffect, useRef, useState } from "react";
import { ApiError, api } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import { dateOnly } from "@/lib/format";
import type { NotificationItem, NotificationPage } from "@/lib/types";
import "./NotificationBell.css";

export default function NotificationBell() {
  const pathname = usePathname();
  const { profile, ready } = useAuth();
  const [unread, setUnread] = useState(0);
  const [open, setOpen] = useState(false);
  const [items, setItems] = useState<NotificationItem[]>([]);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const lastFetch = useRef<number | null>(null);
  const auctionDetail = /^\/auctions\/[^/]+$/.test(pathname);
  const signedIn = ready && !!profile;

  useEffect(() => {
    if (!signedIn) {
      setUnread(0);
      setOpen(false);
      setItems([]);
      lastFetch.current = null;
      return;
    }
    if (auctionDetail) return;
    let initialDelayElapsed = false;
    let interval: number | undefined;
    const poll = () => {
      if (document.visibilityState !== "visible") return;
      const now = Date.now();
      if (lastFetch.current !== null && now - lastFetch.current < 60_000) return;
      lastFetch.current = now;
      api<{ unreadCount: number }>("/api/me/notifications/unread-count")
        .then((response) => setUnread(response.unreadCount))
        .catch(() => {});
    };
    const onVisibility = () => {
      if (initialDelayElapsed && document.visibilityState === "visible") poll();
    };
    const initial = window.setTimeout(() => {
      initialDelayElapsed = true;
      poll();
      interval = window.setInterval(poll, 60_000);
    }, lastFetch.current === null
      ? Math.floor(Math.random() * 60_000)
      : Math.max(0, 60_000 - (Date.now() - lastFetch.current)));
    document.addEventListener("visibilitychange", onVisibility);
    return () => {
      window.clearTimeout(initial);
      if (interval !== undefined) window.clearInterval(interval);
      document.removeEventListener("visibilitychange", onVisibility);
    };
  }, [signedIn, auctionDetail, pathname]);

  const openRecent = async () => {
    const next = !open;
    setOpen(next);
    if (!next) return;
    setLoading(true);
    setError(null);
    try {
      const page = await api<NotificationPage>("/api/me/notifications?size=5");
      setItems(page.items);
    } catch (reason) {
      setError((reason as ApiError).message || "알림을 불러오지 못했어요.");
    } finally {
      setLoading(false);
    }
  };

  if (!signedIn) return null;
  return (
    <div className="notification-bell-wrap">
      <button type="button" className="notification-bell" aria-label={`알림${unread ? ` ${unread}개 안 읽음` : ""}`}
        aria-expanded={open} onClick={openRecent}>
        <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M18 9a6 6 0 0 0-12 0c0 7-3 7-3 9h18c0-2-3-2-3-9M10 21h4" /></svg>
        <span>알림</span>
        {unread > 0 ? <em>{unread > 99 ? "99+" : unread}</em> : null}
      </button>
      {open ? (
        <div className="notification-recent" role="dialog" aria-label="최근 알림">
          <div className="notification-recent-head"><b>최근 알림</b><Link href="/me/notifications" onClick={() => setOpen(false)}>모두 보기</Link></div>
          {loading ? <p className="fq-muted">불러오는 중…</p> : error ? <p className="fq-err" role="alert">{error}</p> : items.length === 0 ?
            <p className="fq-muted">새 알림이 없어요.</p> : items.map((item) => (
              <Link className={`notification-recent-item${item.read ? " is-read" : ""}`} key={item.notificationId}
                href="/me/notifications" onClick={() => setOpen(false)}>
                <b>{item.title}</b><span>{item.body}</span><small>{dateOnly(item.occurredAt)}</small>
              </Link>
            ))}
        </div>
      ) : null}
    </div>
  );
}
