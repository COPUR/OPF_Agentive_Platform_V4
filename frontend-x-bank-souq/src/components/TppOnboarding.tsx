import { useState } from 'react';
import { executeOfJ1Onboarding } from '../api/tppOnboardingWorkflow';

interface TppOnboardingProps {
  apiBaseUrl: string;
  accessToken: string;
}

export function TppOnboarding({ apiBaseUrl, accessToken }: TppOnboardingProps) {
  const [step, setStep] = useState<1 | 2 | 3>(1);
  const [clientId, setClientId] = useState('');
  const [errorMsg, setErrorMsg] = useState('');

  const handleOnboard = async () => {
    setErrorMsg('');
    setStep(2);
    try {
      const res = await executeOfJ1Onboarding(apiBaseUrl, accessToken, {
        tppName: 'AlTareq Agent TPP',
        licenseReference: 'LIC-2026-01',
      });
      setClientId(res.clientId || '');
      setStep(3);
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : 'Provisioning failed');
      setStep(1);
    }
  };

  return (
    <div>
      <div className="page-header">
        <h1>TPP Admission Portal</h1>
        <p>Submit your enterprise documentation. Our Agentive Security workflow verifies and provisions Open Finance clients.</p>
      </div>

      <div className="glass-card" style={{ maxWidth: '600px', margin: '0 auto' }}>
        {errorMsg && (
          <p role="alert" style={{ color: '#ff6b6b', marginBottom: '12px' }}>
            {errorMsg}
          </p>
        )}
        {step === 1 && (
          <div style={{ textAlign: 'center' }}>
            <h3>Upload Documentation</h3>
            <p style={{ color: 'var(--text-secondary)', margin: '16px 0' }}>
              Provide Trade License, AML Policy, and Technical Architecture for OF-J1 admission.
            </p>
            <button className="btn-primary" onClick={handleOnboard}>Submit for Agent Review</button>
          </div>
        )}

        {step === 2 && (
          <div style={{ textAlign: 'center' }}>
            <h3 className="pulsing" style={{ color: 'var(--accent-cyan)' }}>Provisioning Client...</h3>
            <p style={{ color: 'var(--text-secondary)', margin: '16px 0' }}>
              Validating CBUAE license evidence and provisioning OAuth2 credentials.
            </p>
          </div>
        )}

        {step === 3 && (
          <div style={{ textAlign: 'center' }}>
            <h3 style={{ color: '#00ff88' }}>Admission Approved</h3>
            <p style={{ color: 'var(--text-secondary)', margin: '16px 0' }}>
              The Agentive workflow verified your documentation and provisioned IAM credentials.
            </p>
            <div style={{ background: 'rgba(0, 255, 136, 0.1)', padding: '16px', borderRadius: '8px', border: '1px solid rgba(0, 255, 136, 0.3)', marginBottom: '16px' }}>
              <strong style={{ color: '#00ff88' }}>Client ID:</strong> {clientId}
            </div>
            <button className="btn-primary" onClick={() => setStep(1)}>Reset</button>
          </div>
        )}
      </div>
    </div>
  );
}
