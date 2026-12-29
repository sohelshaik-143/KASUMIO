import React, { useEffect, useState } from 'react';
import { Image as ImageIcon } from 'lucide-react';
import api from '../../api/client';

/**
 * Fetches and renders an authenticated backend screenshot URL via Axios blob.
 */
export const AuthenticatedScreenshot = ({
  screenshotUrl,
  alt = 'Project evidence screenshot',
  className = 'w-full h-36 object-cover object-top',
  badgeText = 'Artifact Screenshot',
}) => {
  const [blobUrl, setBlobUrl] = useState(null);

  useEffect(() => {
    let activeUrl = null;
    if (!screenshotUrl) {
      setBlobUrl(null);
      return undefined;
    }
    const relativeUrl = screenshotUrl.replace(/^\/api/, '');
    api.get(relativeUrl, { responseType: 'blob' })
      .then((res) => {
        activeUrl = URL.createObjectURL(res.data);
        setBlobUrl(activeUrl);
      })
      .catch(() => setBlobUrl(null));
    return () => {
      if (activeUrl) URL.revokeObjectURL(activeUrl);
    };
  }, [screenshotUrl]);

  if (!blobUrl) return null;

  return (
    <div className="rounded-xl overflow-hidden border border-paper-border bg-paper-subtle relative">
      <img src={blobUrl} alt={alt} className={className} loading="lazy" />
      {badgeText && (
        <div className="absolute bottom-2 left-2 px-2 py-0.5 bg-black/70 text-[10px] text-white font-medium rounded flex items-center gap-1">
          <ImageIcon className="w-3 h-3" />
          <span>{badgeText}</span>
        </div>
      )}
    </div>
  );
};
