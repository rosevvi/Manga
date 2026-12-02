import * as React from 'react'
import { Label as RadixLabel } from 'radix-ui'
import { cn } from '@/lib/utils'

const Label = React.forwardRef<
  React.ElementRef<typeof RadixLabel.Root>,
  React.ComponentPropsWithoutRef<typeof RadixLabel.Root>
>(({ className, ...props }, ref) => (
  <RadixLabel.Root
    ref={ref}
    className={cn(
      'text-xs font-medium leading-none text-secondary-foreground/90 peer-disabled:cursor-not-allowed peer-disabled:opacity-60',
      className,
    )}
    {...props}
  />
))
Label.displayName = 'Label'

export { Label }
