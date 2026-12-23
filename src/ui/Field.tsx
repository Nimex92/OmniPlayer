import { useId, type InputHTMLAttributes } from 'react';

export function Field({ label, ...props }: { label: string } & InputHTMLAttributes<HTMLInputElement>) {
  const id = useId();
  return (
    <div className="flex flex-col gap-1.5">
      <label htmlFor={id} className="text-sm font-medium text-haze">
        {label}
      </label>
      <input
        id={id}
        className="rounded-xl border border-line bg-plum-2 px-4 py-3 text-fog placeholder:text-haze/60 focus:border-orchid focus:outline-none"
        {...props}
      />
    </div>
  );
}

export function PrimaryButton({ children, ...props }: React.ButtonHTMLAttributes<HTMLButtonElement>) {
  return (
    <button
      className="bg-brand rounded-full px-6 py-3 font-semibold text-white shadow-lg shadow-violet/25 disabled:opacity-50"
      {...props}
    >
      {children}
    </button>
  );
}

export function ErrorText({ children }: { children: React.ReactNode }) {
  if (!children) return null;
  return (
    <p role="alert" className="rounded-xl bg-orchid/10 px-4 py-3 text-sm text-pink-200">
      {children}
    </p>
  );
}
