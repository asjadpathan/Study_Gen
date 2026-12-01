import React from 'react';
import ErrorCard from './ErrorCard';

class ErrorBoundary extends React.Component {
  constructor(props) {
    super(props);
    this.state = { hasError: false, error: null };
  }

  static getDerivedStateFromError(error) {
    return { hasError: true, error };
  }

  componentDidCatch(error, errorInfo) {
    console.error('ErrorBoundary caught render error:', error, errorInfo);
  }

  handleReset = () => {
    this.setState({ hasError: false, error: null });
    if (this.props.onReset) {
      this.props.onReset();
    }
  };

  render() {
    if (this.state.hasError) {
      return (
        <div style={{ padding: '2rem', maxWidth: '640px', margin: '2rem auto' }}>
          <ErrorCard
            status={500}
            title="Unable to render this view"
            message={
              this.state.error?.message
                ? `Something went wrong while rendering this page (${this.state.error.message}).`
                : 'Something went wrong while rendering this page. Please try again or reload.'
            }
            onRetry={this.handleReset}
          />
        </div>
      );
    }

    return this.props.children;
  }
}

export default ErrorBoundary;
