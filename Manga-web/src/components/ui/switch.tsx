import * as React from 'react'
import { Switch as RadixSwitch } from 'radix-ui'
import { cn } from '@/lib/utils'

const Switch = React.forwardRef<
  React.ElementRef<typeof RadixSwitch.Root>,
  React.ComponentPropsWithoutRef<typeof RadixSwitch.Root>
>(({ className, ...props }, ref) => (
  <RadixSwitch.Root
    ref={ref}
    className={cn(
      'peer inline-flex h-5 w-9 shrink-0 cursor-pointer items-center rounded-full border border-white/12 bg-zinc-800 p-0.5 transition-colors duration-200 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring disabled:cursor-not-allowed disabled:opacity-45 data-[state=checked]:border-white/80 data-[state=checked]:bg-zinc-100',
      className,
    )}
    {...props}
  >
    <RadixSwitch.Thumb
      className={cn(
        'pointer-events-none block h-3.5 w-3.5 rounded-full bg-zinc-300 shadow-sm transition-transform duration-200 data-[state=checked]:translate-x-4 data-[state=checked]:bg-zinc-950 data-[state=unchecked]:translate-x-0',
      )}
    />
  </RadixSwitch.Root>
))
Switch.displayName = 'Switch'

export { Switch }
