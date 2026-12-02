import * as React from 'react'
import { cva, type VariantProps } from 'class-variance-authority'
import { cn } from '@/lib/utils'

const buttonVariants = cva(
  'inline-flex items-center justify-center gap-2 whitespace-nowrap rounded-lg text-[13px] font-medium transition-all duration-150 cursor-pointer select-none active:scale-[0.985] disabled:pointer-events-none disabled:opacity-45 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-offset-2 focus-visible:ring-offset-background [&_svg]:pointer-events-none [&_svg]:shrink-0',
  {
    variants: {
      variant: {
        default:
          'bg-primary text-primary-foreground shadow-[0_1px_2px_rgba(0,0,0,0.45),0_0_0_1px_rgba(255,255,255,0.12)] hover:bg-white active:bg-zinc-200',
        secondary:
          'border border-white/[0.1] bg-[#1c1c20] text-zinc-100 hover:border-white/[0.18] hover:bg-[#25252b]',
        outline:
          'border border-white/[0.12] bg-transparent text-zinc-200 hover:border-white/[0.24] hover:bg-white/[0.05] hover:text-white',
        ghost:
          'border border-transparent bg-transparent text-zinc-400 hover:bg-white/[0.06] hover:text-zinc-100',
        destructive:
          'border border-red-500/30 bg-red-500/10 text-red-300 hover:border-red-500/50 hover:bg-red-500/20',
        dangerSolid:
          'bg-red-600 text-white shadow-[0_4px_14px_rgba(220,38,38,0.28)] hover:bg-red-500',
        subtle:
          'border border-white/[0.12] bg-white/[0.08] text-zinc-100 hover:bg-white/[0.14]',
      },
      size: {
        default: 'h-9 px-3.5 py-2',
        sm: 'h-8 rounded-md px-2.5 text-xs',
        lg: 'h-10 rounded-lg px-4 text-sm',
        icon: 'h-8 w-8 rounded-lg p-0',
      },
    },
    defaultVariants: {
      variant: 'default',
      size: 'default',
    },
  },
)

export interface ButtonProps
  extends React.ButtonHTMLAttributes<HTMLButtonElement>,
    VariantProps<typeof buttonVariants> {}

const Button = React.forwardRef<HTMLButtonElement, ButtonProps>(
  ({ className, variant, size, type = 'button', ...props }, ref) => (
    <button
      ref={ref}
      type={type}
      className={cn(buttonVariants({ variant, size, className }))}
      {...props}
    />
  ),
)
Button.displayName = 'Button'

export { Button, buttonVariants }
