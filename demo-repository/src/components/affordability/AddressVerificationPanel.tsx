import { useEffect, useState, type FormEvent } from 'react';
import { ApiError } from '../../api/client';
import { meApi } from '../../api/rocket';
import type { Address, AddressSaveRequest, PostalCodeDistrict } from '../../api/types';
import { errorMessage, useApi } from '../../hooks/useApi';
import { Card, Loading, Notice } from '../app/Ui';
import { Icon } from '../common/Icon';
import { HousingSituationPanel } from './HousingSituationPanel';
import { MonthlyLivingCosts } from './MonthlyLivingCosts';
import sampleAddressCard from '../../assets/sample-address-card-riley.png';

// Address form with postal-code lookup, document check, housing situation and monthly living costs.
export function AddressVerificationPanel({ onUpdated, refreshKey = 0 }: { onUpdated: () => void; refreshKey?: number }) {
  // Saved address plus the form fields, status and messages.
  const addressState = useApi(() => meApi.address(), []);
  const [revision, setRevision] = useState(0);
  const [selected, setSelected] = useState<PostalCodeDistrict | null>(null);
  const [postalError, setPostalError] = useState('');
  const [resolving, setResolving] = useState(false);
  const [postalCode, setPostalCode] = useState('');
  const [street, setStreet] = useState('');
  const [building, setBuilding] = useState('');
  const [unit, setUnit] = useState('');
  const [evidenceFile, setEvidenceFile] = useState<File | null>(null);
  const [saving, setSaving] = useState(false);
  const [verifying, setVerifying] = useState(false);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const current: Address | null = addressState.status === 'ready' ? addressState.data : null;

  // Fill the form from the saved address.
  useEffect(() => {
    if (!current?.available) return;
    setRevision(current.revision);
    setPostalCode(current.postalCode ?? ''); setStreet(current.street ?? '');
    setBuilding(current.building ?? ''); setUnit(current.unit ?? '');
  }, [addressState.status, current?.revision]);

  // Look up the district as soon as a 4-digit postal code is typed.
  useEffect(() => {
    let cancelled = false;
    setSelected(null); setPostalError(''); setResolving(false);
    if (!/^[0-9]{4}$/.test(postalCode)) return;
    setResolving(true);
    meApi.postalCodeDistrict(postalCode)
      .then(value => { if (!cancelled) setSelected(value); })
      .catch(cause => { if (!cancelled) setPostalError(errorMessage(cause)); })
      .finally(() => { if (!cancelled) setResolving(false); });
    return () => { cancelled = true; };
  }, [postalCode]);

  // Save the address; this also starts a new affordability calculation.
  const save = async (event: FormEvent) => {
    event.preventDefault(); setError(''); setNotice(''); setSaving(true);
    if (!selected || selected.postalCode !== postalCode) { setError('Enter a supported Budapest postal code.'); setSaving(false); return; }
    try {
      const body: AddressSaveRequest = { expectedRevision: revision, countryCode: selected.countryCode,
        city: selected.city, districtId: selected.districtId, postalCode, street, building, unit: unit || null };
      const saved = await meApi.saveAddress(body);
      setRevision(saved.address.revision);
      setNotice('Address saved. Verify it below to use local prices.');
      addressState.reload(); onUpdated();
    } catch (cause) {
      setError(cause instanceof ApiError && cause.code === 'REVISION_CONFLICT'
        ? 'This address changed in another session. Reload it before saving.'
        : errorMessage(cause instanceof Error ? cause : new Error(String(cause))));
    } finally { setSaving(false); }
  };

  // Upload a document image and check it against the saved address.
  const verify = async (file: File | null = evidenceFile) => {
    if (!current?.available) return;
    if (!file) { setError('Choose a document image first.'); return; }
    if (!['image/png', 'image/jpeg'].includes(file.type) || file.size > 5 * 1024 * 1024) {
      setError('Choose a PNG or JPEG image smaller than 5 MB.'); return;
    }
    setError(''); setNotice(''); setVerifying(true);
    try {
      const result = await meApi.uploadAddressEvidence(current.revision, file);
      setNotice(`${result.status.replaceAll('_', ' ')} · ${result.checks.join(' · ')}`);
      addressState.reload(); onUpdated();
    } catch (cause) {
      setError(errorMessage(cause instanceof Error ? cause : new Error(String(cause))));
    } finally { setVerifying(false); }
  };

  return <Card icon="pin" title="Address and living costs">
    {addressState.status === 'loading' ? <Loading label="Loading your address…" /> :
      addressState.status === 'error' ? <Notice tone="error">{errorMessage(addressState.error)}</Notice> :
      <>
        <div className="grid gap-6 xl:grid-cols-[1fr_0.8fr]">
          <div>
            <form onSubmit={save} className="space-y-4">
              <div className="grid gap-4 sm:grid-cols-2">
                <div><label className="text-sm font-medium text-gray-700">Postal code<input required maxLength={4} pattern="[0-9]{4}" inputMode="numeric" value={postalCode} onChange={(e) => setPostalCode(e.target.value)} aria-describedby="district-hint" className="mt-1 w-full rounded-lg min-h-11 border border-gray-400 px-3 py-2" /></label>
                  <p id="district-hint" className="mt-1 text-xs text-gray-500" aria-live="polite">{selected?.postalCode === postalCode ? selected.displayName : resolving ? 'Looking up…' : 'Budapest, 4 digits'}</p></div>
                <label className="text-sm font-medium text-gray-700">Street<input required maxLength={160} value={street} onChange={(e) => setStreet(e.target.value)} className="mt-1 w-full rounded-lg min-h-11 border border-gray-400 px-3 py-2" /></label>
                <label className="text-sm font-medium text-gray-700">Building<input required maxLength={40} value={building} onChange={(e) => setBuilding(e.target.value)} className="mt-1 w-full rounded-lg min-h-11 border border-gray-400 px-3 py-2" /></label>
                <label className="text-sm font-medium text-gray-700">Unit (optional)<input maxLength={40} value={unit} onChange={(e) => setUnit(e.target.value)} className="mt-1 w-full rounded-lg min-h-11 border border-gray-400 px-3 py-2" /></label>
              </div>
              {postalError && <Notice tone="error">{postalError}</Notice>}
              <div className="flex flex-wrap items-center gap-3">
                <button disabled={saving || resolving || !selected || selected.postalCode !== postalCode} className="btn-primary px-4 py-2 text-sm disabled:opacity-60"><Icon name="check" />{saving ? 'Saving…' : 'Save address'}</button>
                <span className="text-sm text-gray-600"><strong>{({UNVERIFIED:'Not verified',VERIFIED_DEMO:'Verified demo',NEEDS_REVIEW:'Needs review',MISMATCH:'Address mismatch'} as const)[current?.verificationStatus ?? 'UNVERIFIED']}</strong></span>
              </div>
            </form>
      {current?.available && <div className="mt-5 rounded-md border border-dashed border-gray-300 p-4">
          <h3 className="font-semibold text-gray-800">Verify your address</h3>
          <p className="mt-1 text-sm text-gray-600">Upload a photo or scan of a document that shows your name and this address, such as an address card, utility bill or bank statement (PNG or JPEG, up to 5 MB), or use the prepared sample. Your name, street, building number and postal code must be readable; the postal code confirms your district.</p>
          <p className="mt-2 text-xs text-gray-500">The image is sent to the Jev AI model (TypeSafe) only to check these details, then deleted. Only the result is kept.</p>
          <div className="mt-3 space-y-4">
            <details><summary>View synthetic sample</summary><img src={sampleAddressCard} alt="Synthetic address card for Riley Review, Minta utca 12, Budapest 1051, District V. It is marked sample only and not a real document." className="w-full max-w-sm rounded-md border border-gray-200" /><p className="mt-2 text-xs text-gray-500">A synthetic sample for Riley Review; it is checked the same way as your own document.</p></details>
            <div className="space-y-3">
              <label className="block text-sm font-medium text-gray-700">Choose image
                <input type="file" accept="image/png,image/jpeg" onChange={(e) => setEvidenceFile(e.target.files?.[0] ?? null)} className="mt-1 block w-full min-w-0 text-sm file:mr-3 file:rounded-lg file:border-0 file:bg-gray-100 file:px-3 file:py-2" />
              </label>
              {evidenceFile && <p className="text-xs text-gray-500">Selected: {evidenceFile.name} · {(evidenceFile.size / 1024).toFixed(0)} KB</p>}
              <div className="flex flex-wrap gap-2">
                <button type="button" disabled={verifying} onClick={() => void fetch(sampleAddressCard).then((response) => response.blob()).then((blob) => verify(new File([blob], 'synthetic-address-card.png', { type: 'image/png' })))} className="btn-secondary px-4 py-2 text-sm disabled:opacity-60">{verifying ? 'Checking…' : 'Use the sample card'}</button>
                <button type="button" disabled={verifying || !evidenceFile} onClick={() => verify()} className="btn-secondary px-4 py-2 text-sm disabled:opacity-50">Check my image</button>
              </div>
            </div>
          </div>
        </div>}
            <HousingSituationPanel addressSaved={!!current?.available} refreshKey={`${revision}:${refreshKey}`} onUpdated={onUpdated} />
          </div>
          <MonthlyLivingCosts postalCode={postalCode} resolved={!!selected && selected.postalCode === postalCode}
            savedAddressMatches={!!current?.available && current.postalCode === postalCode && current.districtId === selected?.districtId}
            refreshKey={`${revision}:${current?.verificationStatus}:${refreshKey}`} onUpdated={onUpdated} />
        </div>
        {(error || notice) && <div className="mt-4">{error ? <Notice tone="error">{error}</Notice> : <Notice>{notice}</Notice>}</div>}
      </>}
  </Card>;
}
