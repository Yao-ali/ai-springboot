let redirectToLoginHandler = null

export const registerAuthRedirect = (handler) => {
  redirectToLoginHandler = handler
}

export const redirectToLogin = () => redirectToLoginHandler?.()
